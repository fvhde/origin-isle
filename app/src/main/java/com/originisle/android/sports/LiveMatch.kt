package com.originisle.android.sports

import com.originisle.android.sports.FlashscoreParser.Event
import com.originisle.android.sports.FlashscoreParser.Format
import com.originisle.android.sports.FlashscoreParser.Kind
import com.originisle.android.sports.FlashscoreParser.Side

/**
 * One match as the island shows it, built up from Flashscore's notifications. Flashscore only
 * says what just happened ("End of 2nd quarter. 42 - 36"), so everything that lasts — the period
 * we're in, quarter-by-quarter scores, the last scorer, where the match clock was — is kept here.
 */
class LiveMatch(val id: String) {

    enum class Moment { GOAL, RED_CARD }

    /**
     * A goal or red card on the big card's list under its side: "⚽ Magalhães 63'". [number]: which
     * of its side's goals it was (the side's score with it), so one taken back goes when the score
     * drops below it, and a scorer named again (corrected) lands on the right one.
     */
    class Mark(val side: Side, val red: Boolean, var player: String?, var minute: String?, val number: Int = 0)

    var home = ""
    var away = ""
    var homeScore = 0
    var awayScore = 0
    /** Cricket: each side's score as Flashscore writes it ("165/4 (20)"), null until it has batted. */
    var homeText: String? = null
    var awayText: String? = null
    var format: Format? = null
    /** The sport emoji Flashscore used on goals (⚽ 🏒 …), once seen. */
    var emoji: String? = null
    /** "half", "quarter", "period", "set", "inning". */
    var periodWord: String? = null
    var period = 0
    var inBreak = false
    var started = false
    var finished = false
    /** Points (or games) per finished period, as reported at each period's end. */
    val periodScores = mutableListOf<Pair<Int, Int>>()
    /** The last thing worth a line on the card: "⚽ Magalhães 63'", "🟥 Ramos". */
    var highlight: String? = null
    /** Which side the last goal / red card was for. */
    var highlightSide: Side? = null
    /** Who scored the last goal ("Magalhães"), once Flashscore has said. */
    var scorer: String? = null
    /** Post time of the last notification applied (redeliveries carry the same one). */
    var lastPost = 0L
    /** Goals and red cards so far, oldest first. Only what Flashscore said: a missed alert is missing. */
    val marks = mutableListOf<Mark>()

    /**
     * Whether the last notification applied was the same event as the one before. Flashscore
     * posts every event twice or three times: first the bare event, then again once the crests
     * have downloaded, and for a goal once more when the scorer is known.
     */
    var isRepeat = false
        private set
    private var lastEventKey = ""
    /** When the last goal came in, so a scorer named much later doesn't pop it again. */
    private var goalAt = 0L

    // Match clock (football): the minute shown at [clockAt], and which half that was in.
    private var clockAt = 0L
    private var clockMinute = 0
    private var clockHalf = 0

    val isFootball: Boolean
        get() = emoji == "⚽" || (format == Format.GOALS && periodWord in setOf(null, "half") && emoji == null)

    /**
     * A match shared from Flashscore: names and, if the share had it, the score. A [fresh] share
     * (just made) is the newest score there is; one saved earlier and restored after a restart is
     * older than any alert since, so it only fills in what no alert has given.
     */
    fun seed(
        home: String, away: String, homeScore: Int?, awayScore: Int?,
        homeText: String? = null, awayText: String? = null,
        fresh: Boolean = true,
    ) {
        if (this.home.isEmpty()) this.home = home
        if (this.away.isEmpty()) this.away = away
        started = true
        val newest = fresh || lastPost == 0L
        if (newest && homeScore != null && awayScore != null) {
            this.homeScore = homeScore
            this.awayScore = awayScore
        }
        if (homeText != null || awayText != null) {
            format = format ?: Format.RUNS
            if (homeText != null && (newest || this.homeText == null)) this.homeText = homeText
            if (awayText != null && (newest || this.awayText == null)) this.awayText = awayText
        }
        if (format == null && FlashscoreParser.looksLikePlayers(home, away)) format = Format.SETS
    }

    /** Apply one notification. Returns a moment worth popping the island for, if any. */
    fun apply(e: Event, at: Long): Moment? {
        if (home.isEmpty()) home = e.home
        if (away.isEmpty()) away = e.away
        format = e.format ?: format
        emoji = e.emoji ?: emoji
        periodWord = e.periodWord ?: periodWord
        if (e.homeScore != null && e.awayScore != null) {
            homeScore = e.homeScore
            awayScore = e.awayScore
        }
        e.homeText?.let { homeText = it }
        e.awayText?.let { awayText = it }
        lastPost = at
        val key = "${e.kind}|${e.homeScore}|${e.awayScore}|${e.period}|${e.homeText}|${e.awayText}"
        isRepeat = key == lastEventKey
        lastEventKey = key
        var moment: Moment? = null
        // A goal's moment shows the scorer, so it waits for Flashscore to name them: on the goal
        // itself, or on the copy it posts a little later with the name.
        var scorerLearned = false
        when (e.kind) {
            Kind.PRE_MATCH -> Unit
            Kind.WICKET -> {
                started = true; inBreak = false
                // "Wicket! 127/3": the batting side's new score is the one the alert gave.
                highlight = listOfNotNull("Wicket!", e.homeText ?: e.awayText).joinToString(" ")
            }
            Kind.START -> {
                started = true; inBreak = false; period = maxOf(period, 1)
                setClock(at, 1, 1)
            }
            Kind.GOAL -> {
                started = true; inBreak = false
                highlightSide = e.side
                if (!isRepeat) goalAt = at
                val named = e.player?.let(::shortPlayer)
                scorerLearned = named != null && (!isRepeat || scorer == null) && at - goalAt < SCORER_WAIT_MS
                if (!isRepeat || named != null) scorer = named
                // A new goal is its side's next one; the same goal again may name (or rename) its scorer.
                e.side?.let { side -> noteGoal(side, named, e.minute, byMinute = isRepeat) }
                val who = named ?: sideName(e.side)
                highlight = listOfNotNull(emoji ?: "⚽", who.ifBlank { null }, e.minute?.takeIf { e.player != null })
                    .joinToString(" ")
                e.minute?.let { m -> parseMinute(m)?.let { (min, half) -> setClock(at, min, half) } }
                if (scorerLearned) moment = Moment.GOAL
            }
            Kind.GOALSCORER -> {
                started = true
                e.side?.let { highlightSide = it }
                e.player?.let { scorerLearned = scorer == null; scorer = shortPlayer(it) }
                // Names the scorer of a goal already seen (or corrects it: Fernández, then Haaland),
                // or is all there is of one whose own alert never came.
                (e.side ?: highlightSide)?.let { side -> noteGoal(side, e.player?.let(::shortPlayer), e.minute, byMinute = true) }
                highlight = listOfNotNull(emoji ?: "⚽", e.player?.let(::shortPlayer), e.minute).joinToString(" ")
                e.minute?.let { m -> parseMinute(m)?.let { (min, half) -> setClock(at, min, half) } }
                if (scorerLearned) moment = Moment.GOAL
            }
            Kind.RED_CARD -> {
                // "25' Red card - Nyvelados": Flashscore names the team, not the player.
                highlightSide = e.side ?: when (e.player) {
                    home -> Side.HOME
                    away -> Side.AWAY
                    else -> null
                }
                highlight = listOfNotNull("🟥", e.player?.let(::shortPlayer) ?: sideName(e.side), e.minute).joinToString(" ")
                moment = Moment.RED_CARD
                // The team's name is no player: just the card and the minute on its side's list.
                val player = e.player?.takeIf { it != home && it != away }?.let(::shortPlayer)
                highlightSide?.let { if (!isRepeat) marks += Mark(it, red = true, player, e.minute) }
            }
            Kind.HALF_TIME -> { started = true; inBreak = true; period = maxOf(period, 1) }
            Kind.PERIOD_END -> {
                started = true; inBreak = true
                val n = e.period ?: (period.coerceAtLeast(1))
                period = n
                recordPeriod(n)
            }
            Kind.PERIOD_START -> {
                started = true; inBreak = false
                period = e.period ?: (period + 1)
                if (isFootball && period == 2) setClock(at, 46, 2)
            }
            Kind.FINISHED -> { finished = true; inBreak = false }
            Kind.SCORE -> started = true
        }
        // A goal taken back (VAR): the side's score went below it. Seen or not, from the start of
        // the match or only since the app (re)started, the goal's number says it.
        if (format != Format.SETS && format != Format.RUNS) {
            marks.removeAll { !it.red && it.number > sideScore(it.side) }
        }
        // The same event again (now with its crests, or its scorer): an update, not a new moment.
        return moment.takeUnless { isRepeat && !scorerLearned }
    }

    /**
     * The goal [side] just scored, or one already listed: found by its minute ([byMinute], when the
     * alert is about a goal already seen), else by its number. A name given replaces the one it had.
     */
    private fun noteGoal(side: Side, player: String?, minute: String?, byMinute: Boolean) {
        val number = sideScore(side)
        val goals = marks.filter { it.side == side && !it.red }
        val mark = minute?.takeIf { byMinute }?.let { m -> goals.lastOrNull { it.minute == m } }
            ?: goals.lastOrNull { it.number == number }
        when {
            mark == null -> if (number > 0) marks += Mark(side, red = false, player, minute, number)
            player != null -> { mark.player = player; mark.minute = minute ?: mark.minute }
            mark.minute == null -> mark.minute = minute
        }
    }

    private fun sideScore(side: Side) = if (side == Side.HOME) homeScore else awayScore

    /** One side's goals and red cards for the big card, a line each, the latest [max]. */
    fun markLines(side: Side, max: Int = 4): String {
        val mine = marks.filter { it.side == side }
        val shown = mine.takeLast(max).map { m ->
            val sign = if (m.red) "🟥" else (emoji ?: "⚽")
            listOfNotNull(sign, m.player, m.minute).joinToString(" ")
        }
        val more = mine.size - shown.size
        return (if (more > 0) listOf("+$more") else emptyList<String>()).plus(shown).joinToString("\n")
    }

    /** The current period's score at its end, as a difference from the ones before it. */
    private fun recordPeriod(n: Int) {
        if (periodScores.size != n - 1) return
        if (format == Format.SETS) {
            // A set's end reports games (6 - 4) or the sets count (1 - 0); keep only games.
            if (maxOf(homeScore, awayScore) > 3) periodScores += homeScore to awayScore
            return
        }
        val h = homeScore - periodScores.sumOf { it.first }
        val a = awayScore - periodScores.sumOf { it.second }
        if (h >= 0 && a >= 0) periodScores += h to a
    }

    private fun setClock(at: Long, minute: Int, half: Int) {
        clockAt = at; clockMinute = minute; clockHalf = half
    }

    private fun sideName(side: Side?): String = when (side) {
        Side.HOME -> home
        Side.AWAY -> away
        null -> ""
    }

    /** "67'", "45+2'", or null when the clock isn't known (or is stopped). */
    fun minute(now: Long): String? {
        if (!isFootball || clockHalf == 0 || inBreak || finished) return null
        val m = clockMinute + ((now - clockAt).coerceAtLeast(0) / 60_000).toInt()
        val cap = if (clockHalf == 1) 45 else 90
        return if (m > cap) "$cap+${m - cap}'" else "$m'"
    }

    /** Sets won, for set sports: from the reported sets, or counted from the games. */
    fun sets(): Pair<Int, Int> =
        if (format == Format.SETS && periodScores.isNotEmpty() && maxOf(homeScore, awayScore) > 3) {
            periodScores.count { it.first > it.second } to periodScores.count { it.second > it.first }
        } else homeScore to awayScore

    /** Each side's score as the card shows it: runs and overs for cricket, sets, or the score. */
    fun scoreTexts(): Pair<String, String> = when (format) {
        Format.RUNS -> (homeText ?: NOT_BATTED) to (awayText ?: NOT_BATTED)
        Format.SETS -> sets().let { "${it.first}" to "${it.second}" }
        else -> "$homeScore" to "$awayScore"
    }

    /** The same, short enough for the pill: cricket without the overs ("165/4"). */
    fun pillScores(): Pair<String, String> = scoreTexts().let { (h, a) ->
        if (format == Format.RUNS) h.substringBefore(" (") to a.substringBefore(" (") else h to a
    }

    /** Short status for the card's middle line and the pill. */
    fun status(now: Long): String {
        if (finished) return if (isFootball) "FT" else "Final"
        val word = periodWord
        return when {
            format == Format.SETS -> {
                // Flashscore only says when a set ends, and the next one starts right away.
                val (h, a) = sets()
                "Set ${h + a + 1}"
            }
            word == "quarter" -> when {
                period == 0 -> "Live"
                inBreak && period == 2 -> "Half-time"
                inBreak -> "End Q$period"
                else -> "Q$period"
            }
            word == "period" -> if (period == 0) "Live" else if (inBreak) "End P$period" else "P$period"
            word == "inning" -> if (period == 0) "Live" else "Inning $period"
            isFootball -> when {
                inBreak && period <= 1 -> "HT"
                else -> minute(now) ?: if (period >= 2) "2nd half" else "Live"
            }
            else -> if (inBreak) "Break" else "Live"
        }
    }

    /** The line above the middle: per-period scores for points and sets, else the last highlight. */
    fun topLine(): String? = when {
        format == Format.SETS && periodScores.isNotEmpty() ->
            periodScores.joinToString("  ") { "${it.first}-${it.second}" }
        format == Format.POINTS && periodScores.isNotEmpty() ->
            periodScores.joinToString(" · ") { "${it.first}-${it.second}" }
        else -> highlight
    }

    companion object {
        /** A cricket side that hasn't batted yet. */
        const val NOT_BATTED = "–"

        /** A scorer named later than this after the goal updates the card without popping it. */
        private const val SCORER_WAIT_MS = 3 * 60_000L

        /** "Gabriel Magalhães" -> "Magalhães", "Mbappé K." -> "Mbappé": the line above the score is narrow. */
        fun shortPlayer(name: String): String {
            val n = FlashscoreParser.shortName(name.trim())
            return if (n.length > 12 && n.contains(' ')) n.substringAfterLast(' ') else n
        }

        /** "63'" -> (63, 1); "45+2'" -> (47, 1); "90+3'" -> (93, 2); "78'" -> (78, 2). */
        fun parseMinute(s: String): Pair<Int, Int>? {
            val m = Regex("""(\d{1,3})(?:\+(\d{1,2}))?""").find(s) ?: return null
            val base = m.groupValues[1].toInt()
            val extra = m.groupValues[2].toIntOrNull() ?: 0
            val half = if (base <= 45) 1 else 2
            return (base + extra) to half
        }
    }
}
