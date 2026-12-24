package com.originisle.android.cat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CatCareTest {
    private val hour = 3_600_000L

    @Test fun runsDownAndStopsAtEmpty() {
        val full = CatCare(100f, 100f, 100f, 0)
        val later = full.at(5 * hour)
        assertEquals(50f, later.play, 0.1f)
        assertTrue(later.love > later.food && later.food > later.play)
        val week = full.at(7 * 24 * hour)
        assertEquals(0f, week.food + week.play + week.love, 0f)
    }

    @Test fun readingOftenChangesNothing() {
        var c = CatCare(100f, 100f, 100f, 0)
        for (i in 1..300) c = c.at(i * hour / 60)
        assertEquals(50f, c.play, 0.1f)
    }

    @Test fun aButtonFillsItsOwnMeter() {
        val c = CatCare(20f, 20f, 90f, 0)
        assertEquals(CatCare(55f, 20f, 90f, 0), c.after(CatAction.FEED, 0))
        assertEquals(100f, c.after(CatAction.PET, 0).love, 0f)
    }

    @Test fun asksForWhatItNeedsMost() {
        assertEquals(CatAction.PLAY, CatCare(20f, 10f, 50f, 0).wants)
        assertNull(CatCare(30f, 30f, 30f, 0).wants)
    }

    @Test fun clockSetBackKeepsTheMeters() {
        assertEquals(60f, CatCare(60f, 60f, 60f, 10 * hour).at(0).food, 0f)
    }
}
