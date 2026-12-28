package com.originisle.android.cards

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FlightCardTest {
    private val wallet = "com.google.android.apps.walletnfcrel"

    @Test fun readsEveryPart() {
        val f = FlightText.parse("Boarding in 25 min · AF 1980 · CDG → FCO · Terminal 2F · Gate K21 · Seat 14A")
        assertEquals(FlightText("AF 1980", "CDG", "FCO", gate = "K21", terminal = "2F", seat = "14A"), f)
    }

    @Test fun readsFrench() {
        val f = FlightText.parse("Vol AF1234 · CDG à LIS · Embarquement à 15h45 · Porte B12 · Siège 7C")
        assertEquals(FlightText("AF 1234", "CDG", "LIS", gate = "B12", seat = "7C", boards = "15h45", clock = "15h45"), f)
    }

    @Test fun aGateIsNotAFlight() {
        val f = FlightText.parse("Gate K215 · Departs 2:10\u202fPM")
        assertNull(f.number)
        assertEquals("K215", f.gate)
        assertEquals("2:10 PM", f.clock)
    }

    @Test fun nothingMadeUpFromPlainWords() {
        val f = FlightText.parse("Your flight to Lisbon is on time. Go to the terminal and the gate early.")
        assertEquals(FlightText(), f)
    }

    @Test fun walletsOwnWords() {
        val f = FlightText.parse("Boards at Terminal 3")
        assertEquals(FlightText(terminal = "3"), f)
        assertTrue(FlightCard.isFlight(wallet, "FLIGHT", false, "Boards at Terminal 3"))
    }

    @Test fun thePillsRightSide() {
        fun head(title: String, text: String = "") = FlightCard.headline(title, text, FlightText.parse("$title · $text"))
        assertEquals("Terminal 3", head("Boards at Terminal 3"))
        assertEquals("2:10 PM", head("Boards at Terminal 3", "Departs 2:10\u202fPM"))
        assertEquals("Gate B12", head("Boards at 3:45 PM", "Gate B12"))
        assertEquals("25 min", head("Boarding in 25 min", "Gate B12"))
    }

    @Test fun bothHours() {
        val named = FlightText.parse("AF 1234 · CDG ✈ FCO · Departs 2:10\u202fPM · Arrives 4:25\u202fPM")
        assertEquals("CDG → FCO", named.route)
        assertEquals("2:10 PM" to "4:25 PM", named.departs to named.arrives)
        val span = FlightText.parse("CDG to FCO, 14:10 – 16:25")
        assertEquals("14:10" to "16:25", span.departs to span.arrives)
        assertNull(FlightText.parse("Boards at Terminal 3 · Departs 14:10").boards)
    }

    @Test fun textShownOnlyWhenItSaysMore() {
        assertFalse(FlightText.saysMore("AF 1234 · CDG ✈ FCO · Departs 2:10 PM · Terminal 3"))
        assertFalse(FlightText.saysMore(""))
        assertTrue(FlightText.saysMore("AF 1234 · CDG ✈ FCO · Go to the gate now"))
    }

    @Test fun bothAirportsUntilThereIsMoreToSay() {
        fun pill(title: String, text: String) =
            FlightText.parse("$title · $text").let { FlightCard.pill(title, FlightCard.headline(title, text, it), it) }
        assertEquals(FlightCard.Pill("CDG", "FCO", airports = true), pill("Boards at Terminal 1", "Delayed: CDG to FCO"))
        assertEquals(FlightCard.Pill("FCO", "Gate B12"), pill("Boards at Gate B12", "CDG to FCO"))
        assertEquals(FlightCard.Pill("Gate B12", "25 min"), pill("Boarding in 25 min", "CDG to FCO · Gate B12"))
        assertEquals(FlightCard.Pill("Boards at Terminal 3", "Terminal 3"), pill("Boards at Terminal 3", ""))
    }

    @Test fun trouble() {
        assertEquals(FlightText.Trouble.DELAYED, FlightText.parse("Flight AF1234 delayed").trouble)
        assertEquals(FlightText.Trouble.CANCELED, FlightText.parse("Vol AF1234 annulé").trouble)
    }

    @Test fun onlyWalletsFlights() {
        assertTrue(FlightCard.isFlight(wallet, "FLIGHT", false, "Abflug 14:10"))
        assertTrue(FlightCard.isFlight(wallet, null, true, "Boarding at 15:45"))
        assertFalse(FlightCard.isFlight(wallet, null, false, "Boarding at 15:45"))
        assertFalse(FlightCard.isFlight(wallet, "1004575584", false, "€12.40 at Relay"))
        assertFalse(FlightCard.isFlight("com.whatsapp", "FLIGHT", true, "Boarding"))
    }
}
