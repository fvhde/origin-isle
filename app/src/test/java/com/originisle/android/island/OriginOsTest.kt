package com.originisle.android.island

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OriginOsTest {

    @Test fun fromVivosProperty() {
        assertEquals(15, OriginOs.parse("15.0", null))
        assertEquals(17, OriginOs.parse("17.0", "PD2419_A_17.2.14.2.W10"))
    }

    @Test fun fromTheBuildIdWithoutTheProperty() {
        // The iQOO Z10x in #15, and an X200 Pro mini on OriginOS 7.
        assertEquals(15, OriginOs.parse(null, "PD2445_A_15.0.22.0.W10"))
        assertEquals(17, OriginOs.parse("", "PD2419_A_17.2.14.2.W10"))
    }

    @Test fun unknownElsewhere() {
        assertEquals(0, OriginOs.parse(null, "UP1A.231005.007"))
        assertEquals(0, OriginOs.parse(null, null))
    }

    @Test fun buttonRowFromOriginOs6() {
        assertFalse(OriginOs.hasButtonRow(15))
        assertTrue(OriginOs.hasButtonRow(16))
        assertTrue(OriginOs.hasButtonRow(17))
        // Can't tell: as before.
        assertTrue(OriginOs.hasButtonRow(0))
    }

    @Test fun customCardFromDecember2026Island() {
        assertFalse(OriginOs.hasCustomCard(0))
        assertFalse(OriginOs.hasCustomCard(170_090_050))
        assertTrue(OriginOs.hasCustomCard(170_090_051))
        assertTrue(OriginOs.hasCustomCard(180_000_000))
    }
}
