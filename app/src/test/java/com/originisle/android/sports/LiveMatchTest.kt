package com.originisle.android.sports

import com.originisle.android.sports.FlashscoreParser.Format
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LiveMatchTest {

    private val min = 60_000L

    private fun LiveMatch.on(title: String, text: String, at: Long) =
        apply(FlashscoreParser.parse(title, text)!!, at)

    @Test fun footballClockFromKickoffAndSecondHalf() {
        val m = LiveMatch("x")
        m.on("Arsenal - Chelsea", "⚽ Match started. 0 - 0", 0)
        assertEquals("1'", m.status(0))
        assertEquals("23'", m.status(22 * min + 5_000))
        assertEquals("45+2'", m.status(46 * min))
        m.on("Arsenal - Chelsea", "Half-time. 0 - 0", 48 * min)
        assertEquals("HT", m.status(50 * min))
        m.on("Arsenal - Chelsea", "Start of 2nd half. 0 - 0", 63 * min)
        assertEquals("46'", m.status(63 * min))
        assertEquals("90+1'", m.status(108 * min))
    }

    @Test fun goalThenScorer() {
        val m = LiveMatch("x")
        // No scorer yet: no moment (the card just updates its score).
        assertEquals(null, m.on("Arsenal - Chelsea", "⚽ Goal! [1] - 0", 0))
        assertEquals("⚽ Arsenal", m.highlight)
        assertEquals(1, m.homeScore)
        assertEquals(LiveMatch.Moment.GOAL, m.on("Arsenal - Chelsea", "⚽ Goalscorer: Gabriel Magalhães (63') [1] - 0", 30_000))
        assertEquals("⚽ Magalhães 63'", m.highlight)
        assertEquals("64'", m.status(30_000 + min))
    }

    @Test fun goalCarriesScorerAndMinute() {
        val m = LiveMatch("x")
        assertEquals(LiveMatch.Moment.GOAL, m.on("Nyvelados - Dendele", "⚽ 18' Goal! [3] - 2 Marcos MV", 0))
        assertEquals("⚽ Marcos MV 18'", m.highlight)
        assertEquals("20'", m.status(2 * min))
    }

    @Test fun flashscorePostsEachEventMoreThanOnce() {
        val m = LiveMatch("x")
        // Seen live: the bare goal, then the same goal with its scorer, then a red card twice.
        // The bare goal: no scorer, no moment. The same goal with its scorer: the moment.
        assertEquals(null, m.on("Nyvelados - Dendele", "⚽ Goal! 3 - [3]", 0))
        assertEquals(LiveMatch.Moment.GOAL, m.on("Nyvelados - Dendele", "⚽ 23' Goal! 3 - [3] Lucas Guilherme", 90_000))
        assertEquals(true, m.isRepeat)
        assertEquals("Guilherme", m.scorer) // long names are cut to fit
        assertEquals("⚽ Guilherme 23'", m.highlight)
        // Posted again with the same scorer: nothing new.
        assertEquals(null, m.on("Nyvelados - Dendele", "⚽ 23' Goal! 3 - [3] Lucas Guilherme", 91_000))
        // A scorer named long after the goal updates the card without popping.
        assertEquals(null, m.on("Nyvelados - Dendele", "⚽ Goal! 3 - [4]", 400_000))
        assertEquals(null, m.on("Nyvelados - Dendele", "⚽ 30' Goal! 3 - [4] Marcos MV", 400_000 + 4 * 60_000))
        assertEquals(LiveMatch.Moment.RED_CARD, m.on("Nyvelados - Dendele", "25' Red card - Nyvelados", 450_000))
        assertEquals(FlashscoreParser.Side.HOME, m.highlightSide)
        assertEquals("🟥 Nyvelados 25'", m.highlight)
        assertEquals(null, m.on("Nyvelados - Dendele", "25' Red card - Nyvelados", 461_000))
        // The big card's lists: each goal once, named when Flashscore named it; the red card (it
        // names the team, not the player) as its minute.
        assertEquals("⚽ Guilherme 23'\n⚽ Marcos MV 30'", m.markLines(FlashscoreParser.Side.AWAY))
        assertEquals("🟥 25'", m.markLines(FlashscoreParser.Side.HOME))
    }

    @Test fun marksFollowTheScore() {
        val m = LiveMatch("x")
        m.on("Arsenal - Chelsea", "⚽ Match started. 0 - 0", 0)
        m.on("Arsenal - Chelsea", "⚽ Goal! [1] - 0", min)
        m.on("Arsenal - Chelsea", "⚽ Goalscorer: Gabriel Magalhães (63') [1] - 0", 2 * min)
        assertEquals("⚽ Magalhães 63'", m.markLines(FlashscoreParser.Side.HOME))
        // Only the scorer's line came for this one: it still makes the list.
        m.on("Arsenal - Chelsea", "⚽ Goalscorer: Cole Palmer (71') 1 - [1]", 3 * min)
        assertEquals("⚽ Cole Palmer 71'", m.markLines(FlashscoreParser.Side.AWAY))
        // Taken back: the score goes down, and so does the list.
        m.on("Arsenal - Chelsea", "⚽ Goal! 1 - [2]", 4 * min)
        assertEquals(2, m.marks.count { it.side == FlashscoreParser.Side.AWAY })
        m.on("Arsenal - Chelsea", "⚽ 1 - 1", 5 * min)
        assertEquals("⚽ Cole Palmer 71'", m.markLines(FlashscoreParser.Side.AWAY))
        assertEquals("⚽ Magalhães 63'", m.markLines(FlashscoreParser.Side.HOME))
    }

    @Test fun goalTakenBackAfterARestart() {
        val m = LiveMatch("x")
        // The app (re)started mid-match: the first goal it sees is Newcastle's fifth.
        m.on("Brentford - Newcastle", "⚽ Goal! 1 - [5]", 0)
        m.on("Brentford - Newcastle", "⚽ Goalscorer: Alexander Isak (78') 1 - [5]", 30_000)
        assertEquals("⚽ Isak 78'", m.markLines(FlashscoreParser.Side.AWAY))
        // VAR: no goal. Back to 1 - 4, and the fifth goal leaves the list.
        m.on("Brentford - Newcastle", "⚽ Goal disallowed. 1 - 4", 120_000)
        assertEquals(4, m.awayScore)
        assertEquals("", m.markLines(FlashscoreParser.Side.AWAY))
    }

    @Test fun scorerCorrected() {
        val m = LiveMatch("x")
        m.on("Manchester City - Hull", "⚽ 23' Goal! [1] - 0 Enzo Fernández", 0)
        assertEquals("⚽ Fernández 23'", m.markLines(FlashscoreParser.Side.HOME))
        // Flashscore changes its mind: the same goal, another scorer.
        m.on("Manchester City - Hull", "⚽ Goalscorer: Erling Haaland (23') [1] - 0", 60_000)
        assertEquals("⚽ Haaland 23'", m.markLines(FlashscoreParser.Side.HOME))
        m.on("Manchester City - Hull", "⚽ 23' Goal! [1] - 0 Phil Foden", 90_000)
        assertEquals("⚽ Phil Foden 23'", m.markLines(FlashscoreParser.Side.HOME))
        // A second goal is a second line.
        m.on("Manchester City - Hull", "⚽ 51' Goal! [2] - 0 Erling Haaland", 120_000)
        assertEquals("⚽ Phil Foden 23'\n⚽ Haaland 51'", m.markLines(FlashscoreParser.Side.HOME))
    }

    @Test fun basketballQuarters() {
        val m = LiveMatch("x")
        m.on("Virtus Bologna - Verona", "End of 1st quarter. 20 - 18", 0)
        m.on("Virtus Bologna - Verona", "End of 2nd quarter. 42 - 36", 1)
        assertEquals("Half-time", m.status(2))
        assertEquals("20-18 · 22-18", m.topLine())
        m.on("Virtus Bologna - Verona", "Start of 3rd quarter. 42 - 36", 3)
        assertEquals("Q3", m.status(4))
        m.on("Virtus Bologna - Verona 81 - 75", "Finished. 81 - 75", 5)
        assertEquals("Final", m.status(6))
    }

    @Test fun cricketShare() {
        val m = LiveMatch("x")
        m.seed("Adelaide W", "Melbourne Renegades W", null, null, "37/2 (6.2)", "165/4 (20)")
        assertEquals(Format.RUNS, m.format)
        assertEquals("37/2 (6.2)" to "165/4 (20)", m.scoreTexts())
        assertEquals("37/2" to "165/4", m.pillScores())
        m.on("Adelaide W - Melbourne Renegades W", "Melbourne Renegades W - Wicket! Adelaide W 127/3", 1)
        assertEquals("127/3" to "165/4 (20)", m.scoreTexts())
        assertEquals("Wicket! 127/3", m.topLine())
        m.on("Adelaide W - Melbourne Renegades W", "Melbourne Renegades W - Wicket! Adelaide W 131/4", 2)
        assertEquals(false, m.isRepeat)
        assertEquals("131/4", m.scoreTexts().first)
    }

    @Test fun restoredShareFillsOnlyWhatAlertsDidNotSay() {
        val m = LiveMatch("x")
        m.on("Adelaide W - Melbourne Renegades W", "Melbourne Renegades W - Wicket! Adelaide W 127/3", 1)
        m.seed("Adelaide W", "Melbourne Renegades W", null, null, "74/2 (10.3)", "165/4 (20)", fresh = false)
        assertEquals("127/3" to "165/4 (20)", m.scoreTexts())
        // Shared again just now: that's the newest score.
        m.seed("Adelaide W", "Melbourne Renegades W", null, null, "140/3 (15)", "165/4 (20)")
        assertEquals("140/3 (15)", m.scoreTexts().first)
    }

    @Test fun tennisSets() {
        val m = LiveMatch("x")
        m.on("Zidansek T. - Grabher J.", "Match started.", 0)
        assertEquals("Set 1", m.status(0))
        m.on("Zidansek T. - Grabher J.", "End of 1st set. [1] - 0", 1)
        assertEquals("Set 2", m.status(1)) // the next set starts right away
        m.on("Zidansek T. - Grabher J.", "Start of 2nd set. [1] - 0", 2)
        assertEquals("Set 2", m.status(2))
        assertEquals(1 to 0, m.sets())
    }

    @Test fun tennisSetsWithGames() {
        val m = LiveMatch("x")
        m.on("Zidansek T. - Grabher J.", "End of 1st set. [6] - 4", 0)
        m.on("Zidansek T. - Grabher J.", "End of 2nd set. 3 - [6]", 1)
        assertEquals("6-4  3-6", m.topLine())
        assertEquals(1 to 1, m.sets())
    }

    @Test fun hockeyPeriods() {
        val m = LiveMatch("x")
        m.on("Austria W - USA W", "🏒 Goal! 0 - [8]", 0)
        assertNull(m.minute(0))
        m.on("Austria W - USA W", "End of 2nd period. 0 - 8", 1)
        assertEquals("End P2", m.status(1))
    }

    @Test fun minutes() {
        assertEquals(63 to 2, LiveMatch.parseMinute("63'"))
        assertEquals(23 to 1, LiveMatch.parseMinute("23'"))
        assertEquals(47 to 1, LiveMatch.parseMinute("45+2'"))
        assertEquals(93 to 2, LiveMatch.parseMinute("90+3'"))
    }
}
