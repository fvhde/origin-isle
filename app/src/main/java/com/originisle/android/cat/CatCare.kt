package com.originisle.android.cat

/** What the big card's buttons do for the cat, with what it does about it in its room. */
enum class CatAction(val anim: RoomAnim) {
    FEED(RoomAnim.EAT), PLAY(RoomAnim.PLAY), PET(RoomAnim.PET),
}

/**
 * How the cat's doing: three meters, 0 to 100, as they were at [at] (ms). They run down on their own
 * and a button fills its one back up. Empty is as bad as it gets: a hungry cat asks, nothing more.
 */
data class CatCare(val food: Float, val play: Float, val love: Float, val at: Long) {

    /** The meters at [now]. A clock set back leaves them as they are. */
    fun at(now: Long): CatCare {
        val hours = (now - at).coerceAtLeast(0) / 3_600_000f
        fun left(level: Float, lasts: Float) = (level - hours * 100 / lasts).coerceIn(0f, 100f)
        return CatCare(left(food, FOOD_HOURS), left(play, PLAY_HOURS), left(love, LOVE_HOURS), now)
    }

    fun after(action: CatAction, now: Long): CatCare = at(now).run {
        fun up(level: Float) = (level + BOOST).coerceAtMost(100f)
        when (action) {
            CatAction.FEED -> copy(food = up(food))
            CatAction.PLAY -> copy(play = up(play))
            CatAction.PET -> copy(love = up(love))
        }
    }

    /** What it wants most, once a meter's low; null while it's fine. */
    val wants: CatAction?
        get() = listOf(CatAction.FEED to food, CatAction.PLAY to play, CatAction.PET to love)
            .minBy { it.second }.takeIf { it.second < LOW }?.first

    val happy: Boolean get() = minOf(food, play, love) >= HAPPY

    companion object {
        const val LOW = 25f
        const val HAPPY = 65f
        const val BOOST = 35f
        /** From full to empty. */
        const val FOOD_HOURS = 12f
        const val PLAY_HOURS = 10f
        const val LOVE_HOURS = 16f

        /** A cat just moved in: fine, with room for some attention. */
        fun new(now: Long) = CatCare(50f, 50f, 50f, now)
    }
}
