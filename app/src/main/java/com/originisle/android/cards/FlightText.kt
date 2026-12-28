package com.originisle.android.cards

/**
 * What a flight notification's words say. Google writes them on its side and they change with the
 * flight and the language, so every part may be missing; the card shows the words themselves too.
 */
data class FlightText(
    val number: String? = null, val from: String? = null, val to: String? = null,
    val gate: String? = null, val terminal: String? = null, val seat: String? = null,
    val departs: String? = null, val arrives: String? = null, val boards: String? = null,
    /** The first hour there is, whatever it's for. */
    val clock: String? = null, val trouble: Trouble? = null,
) {
    val route: String? get() = if (from != null && to != null) "$from → $to" else null

    enum class Trouble { DELAYED, CANCELED }

    companion object {
        private val GATE = Regex("""\b(?i:gate|porte)\s*:?\s*([A-Z]?\d{1,3}[A-Z]?)\b""")
        private val TERMINAL = Regex("""\b(?i:terminal)\s*:?\s*(\d[A-Z]?|[A-Z]\d?)\b""")
        private val SEAT = Regex("""\b(?i:seat|siège|place)\s*:?\s*(\d{1,2}[A-K])\b""")
        private val ROUTE = Regex("""\b([A-Z]{3})\s*(?:→|➔|✈|›|>|-|–|—|to|à|vers)\s*([A-Z]{3})\b""")
        /** "AF1234", "U2 4567": two letters, or a letter and a digit with a longer number after. */
        private val NUMBER = Regex("""\b([A-Z]{2})\s?(\d{1,4})\b|\b([A-Z]\d|\d[A-Z])\s?(\d{3,4})\b""")
        private const val HOUR = """\b\d{1,2}[:h]\d{2}(?:\s?[AaPp]\.?[Mm]\b\.?)?"""
        private val CLOCK = Regex(HOUR)
        private fun hourOf(what: String) = Regex("""(?i)\b(?:$what)(?:\s+(?:at|à))?\s*:?\s*($HOUR)""")
        private val DEPARTS = hourOf("departs|departure|departing|leaves|départ|part")
        private val ARRIVES = hourOf("arrives|arrival|arriving|lands|arrivée|arrive")
        private val BOARDS = hourOf("boards|boarding|embarquement")
        private val FROM_TO = Regex("""($HOUR)\s*(?:→|-|–|—)\s*($HOUR)""")
        private val CANCELED = Regex("""(?i)\b(?:cancell?ed|annulé)""")
        private val DELAYED = Regex("""(?i)\b(?:delayed|retardé|retard)\b""")

        /** Wallet's own words for a flight, when nothing else says it's one. */
        private val ABOUT = Regex("""(?i)\b(?:flight|boarding|gate|vol|embarquement|porte)\b""")

        fun isAbout(text: String) = ABOUT.containsMatchIn(text)

        /** Times come with a narrow no-break space before AM/PM. */
        private fun plain(text: String) = text.replace('\u202f', ' ').replace('\u00a0', ' ')

        /** Whether [text] says anything beyond the parts the card shows on their own. */
        fun saysMore(text: String): Boolean =
            listOf(FROM_TO, DEPARTS, ARRIVES, BOARDS, ROUTE, GATE, TERMINAL, SEAT, CLOCK, NUMBER)
                .fold(plain(text)) { s, r -> s.replace(r, " ") }
                .replace(Regex("""(?i)\b(?:flight|vol)\b"""), " ").any { it.isLetterOrDigit() }

        fun parse(text: String): FlightText {
            val t = plain(text)
            val route = ROUTE.find(t)?.groupValues
            val span = FROM_TO.find(t)?.groupValues
            // The gate's "K21" looks like a flight's: out of the way first.
            val rest = listOf(GATE, TERMINAL, SEAT, CLOCK).fold(t) { s, r -> s.replace(r, " | ") }
            return FlightText(
                number = NUMBER.find(rest)?.groupValues?.drop(1)?.filter { it.isNotEmpty() }?.joinToString(" "),
                from = route?.get(1),
                to = route?.get(2),
                gate = GATE.find(t)?.groupValues?.get(1),
                terminal = TERMINAL.find(t)?.groupValues?.get(1),
                seat = SEAT.find(t)?.groupValues?.get(1),
                departs = DEPARTS.find(t)?.groupValues?.get(1) ?: span?.get(1),
                arrives = ARRIVES.find(t)?.groupValues?.get(1) ?: span?.get(2),
                boards = BOARDS.find(t)?.groupValues?.get(1),
                clock = CLOCK.find(t)?.value?.trim(),
                trouble = when {
                    CANCELED.containsMatchIn(t) -> Trouble.CANCELED
                    DELAYED.containsMatchIn(t) -> Trouble.DELAYED
                    else -> null
                },
            )
        }
    }
}
