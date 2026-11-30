package com.originisle.android.cat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class IslandCatTest {

    private fun steps(cat: IslandCat, n: Int) = List(n) { cat.next() }

    @Test fun goesRoundTheCamera() {
        val all = steps(IslandCat(Random(1)), 200)
        assertTrue(all.any { it.side == Side.LEFT } && all.any { it.side == Side.RIGHT })
        // Leaving one side is always followed by arriving on the other.
        all.zipWithNext().forEach { (a, b) ->
            when (a.anim) {
                CatAnim.LEAVE -> assertEquals(CatStep(a.side.other, CatAnim.ARRIVE, b.ms), b)
                CatAnim.LEAP -> assertEquals(CatStep(a.side.other, CatAnim.LAND, b.ms), b)
                else -> Unit
            }
        }
        // And only ever turns up on the other side that way.
        all.zipWithNext().filter { (a, b) -> a.side != b.side }.forEach { (a, _) ->
            assertTrue(a.anim == CatAnim.LEAVE || a.anim == CatAnim.LEAP)
        }
    }

    @Test fun onesThatStopArePlayedToTheEnd() {
        for (seed in 0 until 20) {
            steps(IslandCat(Random(seed)), 300).filter { !it.anim.loops }.forEach {
                assertTrue("${it.anim} cut short", it.ms >= it.anim.ms)
            }
        }
    }

    @Test fun changesRarely() {
        // Every change fades the slot: on average well over ten seconds between them.
        for (seed in 0 until 10) {
            val all = steps(IslandCat(Random(seed)), 300)
            assertTrue(all.sumOf { it.ms } / all.size > 10_000)
        }
    }

    @Test fun usesEveryAnimation() {
        val cat = IslandCat(Random(3))
        val seen = steps(cat, 300).map { it.anim }.toMutableSet()
        cat.onCameraOn()
        seen += steps(cat, 30).map { it.anim }
        assertEquals(CatAnim.entries.toSet(), seen)
    }

    @Test fun mostlyNapsAtNight() {
        fun napShare(sleepy: Boolean): Double {
            val all = (0 until 10).flatMap { steps(IslandCat(Random(it), sleepy = { sleepy }), 200) }
            return all.filter { it.anim == CatAnim.NAP }.sumOf { it.ms }.toDouble() / all.sumOf { it.ms }
        }
        assertTrue(napShare(sleepy = true) > 0.8)
        assertTrue(napShare(sleepy = false) < 0.6)
    }

    @Test fun cameraOnAlertsThenWatchesUntilOff() {
        val cat = IslandCat(Random(4), sleepy = { true })
        steps(cat, 5)
        cat.onCameraOn()
        val first = cat.next()
        assertEquals(CatAnim.ALERT, first.anim)
        val watching = steps(cat, 50)
        assertTrue(watching.none { it.anim == CatAnim.NAP })
        assertTrue(watching.count { it.anim == CatAnim.WATCH } > 20)
        cat.onCameraOff()
        assertTrue(steps(cat, 60).any { it.anim == CatAnim.NAP })
    }

    @Test fun alertShowsWhereTheCatIsHeaded() {
        val cat = IslandCat(Random(5))
        var step = cat.next()
        while (step.anim != CatAnim.LEAVE && step.anim != CatAnim.LEAP) step = cat.next()
        cat.onCameraOn()
        assertEquals(step.side.other, cat.next().side)
    }

    @Test fun restsWhereItIs() {
        val cat = IslandCat(Random(6))
        var step = cat.next()
        while (step.anim != CatAnim.LEAVE) step = cat.next()
        assertEquals(CatStep(step.side.other, CatAnim.NAP, 0), cat.resting())
    }
}
