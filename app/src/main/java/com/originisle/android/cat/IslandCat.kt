package com.originisle.android.cat

import kotlin.random.Random

/** Which of the pill's two icon slots the cat is in: left or right of the camera. */
enum class Side {
    LEFT, RIGHT;

    val other: Side get() = if (this == LEFT) RIGHT else LEFT
}

/** What the island shows next: [anim] in the slot on [side], for [ms] before the step after. */
data class CatStep(val side: Side, val anim: CatAnim, val ms: Long)

/**
 * What the cat in the island does, with no Android in it: [next] hands out the next step.
 *
 * The cat lives in the pill's two icon slots, either side of the camera, and goes round it: it
 * walks out of one slot toward the camera and in at the other, or crouches and leaps over it, then
 * settles in to sit, swat and pounce at it ([CatAnim]). Now and then it stays put a while, or
 * curls up for a nap; at night ([sleepy]) it mostly naps. While the front camera is on
 * ([onCameraOn]) it keeps after it, leaping from side to side.
 *
 * Each step is a whole animation the island plays by itself. Changing it fades the slot out and in,
 * so steps are long, and an arrival carries on into settling in rather than being a step of its own:
 * going round the camera costs one fade, as it sets off.
 */
class IslandCat(
    private val random: Random = Random.Default,
    private val sleepy: () -> Boolean = { false },
) {
    private val queue = ArrayDeque<CatStep>()
    private var watching = false

    /** Where the cat will be once the queued steps have played. */
    private var side = Side.LEFT

    var current = CatStep(Side.LEFT, CatAnim.DAY, 0)
        private set

    fun next(): CatStep {
        if (queue.isEmpty()) plan()
        current = queue.removeFirst()
        return current
    }

    /** The side it's on, or on its way to when it's between slots. */
    val here: Side
        get() = if (current.anim == CatAnim.LEAVE || current.anim == CatAnim.LEAP) current.side.other else current.side

    /** The front camera came on: a "!", then after it until it goes off. */
    fun onCameraOn() {
        if (watching) return
        watching = true
        restart()
        add(CatAnim.ALERT, CatAnim.ALERT.ms)
    }

    fun onCameraOff() {
        watching = false
    }

    /** The screen went off: curled up asleep where it is, for the always-on display. */
    fun resting() = CatStep(here, CatAnim.NAP, 0)

    /** Starts over from where the cat is (the screen came back on, or the camera). */
    fun restart() {
        queue.clear()
        side = here
    }

    private fun add(anim: CatAnim, ms: Long) {
        queue += CatStep(side, anim, ms)
    }

    private fun plan() {
        if (watching) {
            add(CatAnim.WATCH, ms(15_000, 30_000))
            if (random.nextInt(5) < 2) goRound(leap = true)
            return
        }
        val napChance = if (sleepy()) 75 else 18
        when {
            random.nextInt(100) < napChance -> {
                if (random.nextInt(4) == 0) goRound(leap = false)
                add(CatAnim.NAP, if (sleepy()) ms(240_000, 720_000) else ms(40_000, 120_000))
            }
            random.nextInt(100) < 65 -> goRound(leap = random.nextInt(5) < 2)
            else -> add(CatAnim.DAY, CatAnim.DAY.ms * (2 + random.nextInt(3)))
        }
    }

    /**
     * Off toward the camera and round to its other side, walking or with a leap. The arrival plays
     * its settling in through to its last frame.
     */
    private fun goRound(leap: Boolean) {
        val out = if (leap) CatAnim.LEAP else CatAnim.LEAVE
        val back = if (leap) CatAnim.LAND else CatAnim.ARRIVE
        // A beat past the camera, out of both slots.
        add(out, out.ms + BEHIND_CAMERA_MS)
        side = side.other
        add(back, back.ms)
    }

    private fun ms(from: Long, until: Long) = random.nextLong(from, until)

    companion object {
        const val BEHIND_CAMERA_MS = 300L
    }
}
