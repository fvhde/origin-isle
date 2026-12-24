package com.originisle.android.cards

import android.app.KeyguardManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.Icon
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.widget.RemoteViews
import com.originisle.android.MainActivity
import com.originisle.android.R
import com.originisle.android.cat.CatAction
import com.originisle.android.cat.CatAnim
import com.originisle.android.cat.CatAnimations
import com.originisle.android.cat.CatCare
import com.originisle.android.cat.CatCoat
import com.originisle.android.cat.CatStep
import com.originisle.android.cat.IslandCat
import com.originisle.android.cat.RoomAnim
import com.originisle.android.cat.Side
import com.originisle.android.island.OriginIslandConstants
import com.originisle.android.island.PlaygroundService
import com.originisle.android.service.CatActionReceiver
import com.originisle.android.ui.PREFS_NAME
import java.time.LocalTime

/**
 * A pixel cat living in the island: a live card that's always up, the cat in one of the pill's two
 * icon slots, either side of the camera, going round it and playing with it ([IslandCat]).
 *
 *  - The slot's icon is an animation ([CatAnimations]) the island plays by itself. vivo fades the
 *    slot out and in whenever the icon changes, so the card only changes when the cat changes what
 *    it's doing. While it's round on the right, the left slot holds its yarn ball (vivo borders that
 *    slot's icon even when it's empty); the right slot, unbordered, is left empty.
 *  - vivo redraws the pill when a card's text changes, not for a new icon alone, so every other
 *    post carries an invisible character.
 *  - It holds the front: vivo puts in front whichever card's node went up last, so every post
 *    raises the cat's, and another card going up has it posted again a moment later ([bump]).
 *  - vivo dropped it, or it was swiped away: back up at its next step. "Stop all" ([hold]) keeps it
 *    down until the screen next comes on.
 *  - The screen going off leaves it asleep for the always-on display, and nothing more is posted
 *    until it's back on.
 *  - The front camera coming on (not face unlock) has it after the camera until it goes off.
 *
 * Where the island draws our own layouts ([BigCards]) a tap opens its room: Feed, Play and Pet, each
 * with a meter that runs down over the day ([CatCare]). While that's open the pill's steps wait, as
 * every post starts the room's animation over.
 */
object CatCard {

    /** Fixed cast id, next to the other built-in cards'. */
    const val ID = 35005
    const val KEY_ENABLED = "cat_enabled"
    const val KEY_COAT = "cat_coat"

    /** After another card goes up, how long until the cat takes the front back. */
    private const val BUMP_DELAY_MS = 1_500L

    private val handler = Handler(Looper.getMainLooper())
    private var app: Context? = null
    private val cat = IslandCat(sleepy = { LocalTime.now().hour.let { it >= 23 || it < 7 } })
    private var screenOn = true
    private var held = false
    /** Posts since the card last went up; 0 = it isn't up. */
    private var posts = 0
    /** What's up on the island now. */
    private var shown: CatStep? = null
    /** Raised on every post. Starts far above ScoreCard's (seconds since late 2023, tens of millions). */
    private var node = 2_000_000_000

    private val frontCameras = HashMap<String, Boolean>()
    private val frontInUse = HashSet<String>()

    /** What a button has it doing in its room, and until when. */
    private var acting: CatAction? = null
    private var actingUntil = 0L
    private val acted = Runnable { acting = null; redrawRoom() }

    private val tick = Runnable { tick() }
    private val bump = Runnable { bump() }

    /** Up on the island right now: ScoreCard leaves it a slot. */
    val isUp: Boolean get() = ID in PlaygroundService.activeCardIds

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            screenOn = intent.action != Intent.ACTION_SCREEN_OFF
            handler.removeCallbacks(tick)
            handler.removeCallbacks(bump)
            if (screenOn) {
                held = false
                cat.restart()
                handler.post(tick)
            } else if (posts > 0 && enabled()) {
                // Asleep for the always-on display; nothing more until the screen's back.
                app?.let { post(it, cat.resting()) }
            }
        }
    }

    private val cameraCallback = object : CameraManager.AvailabilityCallback() {
        override fun onCameraUnavailable(cameraId: String) {
            val context = app ?: return
            if (!isFront(context, cameraId)) return
            // Face unlock opens it while the phone is locked: not worth getting up for.
            if (context.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == true) return
            frontInUse += cameraId
            cat.onCameraOn()
            if (screenOn && posts > 0) {
                handler.removeCallbacks(tick)
                handler.post(tick)
            }
        }

        override fun onCameraAvailable(cameraId: String) {
            if (frontInUse.remove(cameraId) && frontInUse.isEmpty()) cat.onCameraOff()
        }
    }

    /** Called when the notification listener connects (which is what keeps our process alive). */
    fun start(context: Context) {
        if (app != null) return
        val ctx = context.applicationContext
        app = ctx
        screenOn = ctx.getSystemService(PowerManager::class.java)?.isInteractive != false
        val screen = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
        }
        runCatching { ctx.registerReceiver(screenReceiver, screen, Context.RECEIVER_NOT_EXPORTED) }
        runCatching { ctx.getSystemService(CameraManager::class.java)?.registerAvailabilityCallback(cameraCallback, handler) }
        PlaygroundService.onCardPosted = { id -> if (id != ID) onOtherCard() }
        sync()
    }

    fun stop() {
        val ctx = app ?: return
        handler.removeCallbacks(tick)
        handler.removeCallbacks(bump)
        handler.removeCallbacks(acted)
        BigCards.unwatch(ctx, CARD)
        runCatching { ctx.unregisterReceiver(screenReceiver) }
        runCatching { ctx.getSystemService(CameraManager::class.java)?.unregisterAvailabilityCallback(cameraCallback) }
        PlaygroundService.onCardPosted = null
        frontInUse.clear()
        cat.onCameraOff()
        app = null
    }

    /** The switch or the coat changed. */
    fun onSettingsChanged(context: Context) {
        held = false
        if (app == null) start(context) else sync()
    }

    /** "Stop all": off the island until the screen next comes on (or the switch is touched). */
    fun hold() {
        held = true
        handler.removeCallbacks(tick)
        handler.removeCallbacks(bump)
        app?.let { BigCards.unwatch(it, CARD) }
        posts = 0
        shown = null
    }

    /** Feed, Play or Pet: its meter goes up, and the cat does something about it. */
    fun onAction(context: Context, action: CatAction) {
        val ctx = context.applicationContext
        if (app == null) start(ctx)
        val now = System.currentTimeMillis()
        // Busy: tapping on fills nothing until it's done.
        if (acting != null && now < actingUntil) return
        save(ctx, care(ctx).after(action, now))
        acting = action
        actingUntil = now + action.anim.ms
        handler.removeCallbacks(acted)
        handler.postDelayed(acted, action.anim.ms)
        redrawRoom()
    }

    private fun care(context: Context): CatCare {
        val now = System.currentTimeMillis()
        val p = context.getSharedPreferences(PREFS_NAME, 0)
        if (!p.contains(KEY_CARE_AT)) return CatCare.new(now).also { save(context, it) }
        return CatCare(
            p.getFloat(KEY_FOOD, 0f), p.getFloat(KEY_PLAY, 0f), p.getFloat(KEY_LOVE, 0f), p.getLong(KEY_CARE_AT, now),
        ).at(now)
    }

    private fun save(context: Context, care: CatCare) = context.getSharedPreferences(PREFS_NAME, 0).edit()
        .putFloat(KEY_FOOD, care.food).putFloat(KEY_PLAY, care.play).putFloat(KEY_LOVE, care.love)
        .putLong(KEY_CARE_AT, care.at).apply()

    private fun redrawRoom() {
        val ctx = app ?: return
        val now = shown ?: return
        if (enabled() && !held && screenOn && BigCards.isOpen(ctx, CARD)) post(ctx, now)
    }

    /** Its room opened: draw it, open. Closed: on with the pill. */
    private fun onRoom(open: Boolean) {
        handler.removeCallbacks(tick)
        if (open) redrawRoom() else if (screenOn) handler.post(tick)
    }

    private fun enabled(): Boolean =
        app?.getSharedPreferences(PREFS_NAME, 0)?.getBoolean(KEY_ENABLED, false) == true

    private fun sync() {
        val ctx = app ?: return
        handler.removeCallbacks(tick)
        if (enabled()) {
            handler.post(tick)
        } else if (posts > 0 || isUp) {
            posts = 0
            shown = null
            ctx.startService(
                Intent(ctx, PlaygroundService::class.java)
                    .setAction(PlaygroundService.ACTION_CANCEL)
                    .putExtra("id", ID)
                    .putExtra("oi_scene", SCENE),
            )
        }
    }

    private fun tick() {
        val ctx = app ?: return
        if (!enabled() || held || !screenOn) return
        // Gone without us (vivo dropped it, or a swipe): up again as a new card.
        if (posts > 0 && !isUp) posts = 0
        // Its room's open: the pill can't be seen. [onRoom] carries on; this is in case it's missed.
        if (BigCards.isOpen(ctx, CARD)) {
            handler.removeCallbacks(tick)
            handler.postDelayed(tick, ROOM_WAIT_MS)
            return
        }
        handler.removeCallbacks(tick)
        val step = cat.next()
        post(ctx, step)
        handler.postDelayed(tick, step.ms)
    }

    /** Another card went up: once vivo has put it in front, take the front back. */
    private fun onOtherCard() {
        if (posts == 0) return
        handler.removeCallbacks(bump)
        handler.postDelayed(bump, BUMP_DELAY_MS)
    }

    /**
     * Posted again as it is, a node higher. The island restarts the animation when it does, so a
     * walk or a landing isn't interrupted: its next step, a moment later, takes the front instead.
     */
    private fun bump() {
        val ctx = app ?: return
        val now = shown ?: return
        if (!enabled() || held || !screenOn || posts == 0) return
        if (now.anim.loops && !BigCards.isOpen(ctx, CARD)) post(ctx, now)
    }

    private fun post(context: Context, step: CatStep) {
        val coat = CatCoat.from(context.getSharedPreferences(PREFS_NAME, 0).getString(KEY_COAT, null))
        val picture = Icon.createWithResource(context, CatAnimations.drawable(coat, step.side, step.anim))
        val empty = Icon.createWithResource(context, R.drawable.ic_transparent)
        val yarn = Icon.createWithResource(context, CatAnimations.YARN)
        val left = step.side == Side.LEFT
        val big = BigCards.enabled(context)
        val click = PendingIntent.getActivity(
            context, ID, Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val intent = Intent(context, PlaygroundService::class.java).apply {
            action = PlaygroundService.ACTION_START
            putExtra("id", ID)
            // Live: never "Hide after", and OriginOS keeps an ongoing card up.
            putExtra("is_ongoing", true)
            putExtra("oi_scene", SCENE)
            putExtra("oi_template", OriginIslandConstants.TEMPLATE_BASE) // 4
            putExtra("title", "Cat")
            putExtra("text", label(step.anim) + if (!big && posts % 2 == 1) "​" else "")
            // Pill: the cat in the slot it's in; its yarn on the left while it's away, else empty.
            putExtra("oi_left_content", "")
            putExtra("oi_left_icon", if (left) picture else yarn)
            putExtra("oi_large_icon", picture)
            putExtra("oi_right_template", OriginIslandConstants.TEMPLATE_RIGHT_ISLAND_TEXT_ICON) // 4
            putExtra("oi_right_icon", if (left) empty else picture)
            putExtra("oi_show_right_icon", true)
            putExtra("oi_right_content", "")
            putExtra("icon_res", R.drawable.ic_cat)
            putExtra("oi_force_show", posts == 0)
            putExtra("oi_new_node", ++node)
            putExtra("click_resp", click)
        }
        if (big) {
            val watched = BigCards.watch(context, CARD, ID) { _, open -> onRoom(open) }
            BigCards.dress(context, intent, CARD, room(context, coat, step, click), BigCards.isOpen(context, CARD), watched)
        }
        runCatching { context.startService(intent) }
        posts++
        shown = step
    }

    private fun room(context: Context, coat: CatCoat, step: CatStep, click: PendingIntent): RemoteViews {
        val care = care(context)
        val doing = acting?.takeIf { System.currentTimeMillis() < actingUntil }
        val anim = doing?.anim ?: if (step.anim == CatAnim.NAP) RoomAnim.NAP else RoomAnim.IDLE
        val night = LocalTime.now().hour.let { it >= 20 || it < 7 }
        // What's in the bowl stays while it eats.
        val full = care.food >= CatCare.LOW
        return RemoteViews(context.packageName, R.layout.island_card_cat).apply {
            setTextViewText(R.id.cat_mood, mood(doing, anim, care))
            setImageViewResource(
                R.id.cat_room,
                when {
                    night -> if (full) R.drawable.cat_room_night_full else R.drawable.cat_room_night_empty
                    else -> if (full) R.drawable.cat_room_day_full else R.drawable.cat_room_day_empty
                },
            )
            removeAllViews(R.id.cat_stage)
            addView(R.id.cat_stage, RemoteViews(context.packageName, CatAnimations.room(coat, anim)))
            meter(R.id.cat_feed_level, care.food)
            meter(R.id.cat_play_level, care.play)
            meter(R.id.cat_pet_level, care.love)
            setOnClickPendingIntent(R.id.cat_feed, tap(context, CatAction.FEED))
            setOnClickPendingIntent(R.id.cat_play, tap(context, CatAction.PLAY))
            setOnClickPendingIntent(R.id.cat_pet, tap(context, CatAction.PET))
            setOnClickPendingIntent(R.id.cat_root, click)
        }
    }

    private fun RemoteViews.meter(id: Int, level: Float) {
        setProgressBar(id, 100, level.toInt(), false)
        val color = if (level < CatCare.LOW) 0xFFFF6B5E.toInt() else Color.WHITE
        setColorStateList(id, "setProgressTintList", ColorStateList.valueOf(color))
    }

    private fun tap(context: Context, action: CatAction): PendingIntent = PendingIntent.getBroadcast(
        context, ID + 1 + action.ordinal,
        Intent(context, CatActionReceiver::class.java).putExtra(CatActionReceiver.EXTRA_ACTION, action.name),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun mood(doing: CatAction?, anim: RoomAnim, care: CatCare) = when (doing) {
        CatAction.FEED -> "Eating"
        CatAction.PLAY -> "Playing"
        CatAction.PET -> "Purring"
        null -> when (care.wants) {
            CatAction.FEED -> "Hungry"
            CatAction.PLAY -> "Bored"
            CatAction.PET -> "Wants a cuddle"
            null -> if (anim == RoomAnim.NAP) "Napping" else if (care.happy) "Happy" else "Doing fine"
        }
    }

    /** What the expanded card says it's doing. */
    private fun label(anim: CatAnim) = when (anim) {
        CatAnim.NAP -> "Napping"
        CatAnim.WATCH, CatAnim.ALERT -> "Playing with the camera"
        CatAnim.LEAVE, CatAnim.LEAP, CatAnim.ARRIVE, CatAnim.LAND -> "Going round the camera"
        CatAnim.DAY -> "Sitting by the camera"
    }

    private fun isFront(context: Context, id: String): Boolean = frontCameras.getOrPut(id) {
        runCatching {
            context.getSystemService(CameraManager::class.java)?.getCameraCharacteristics(id)
                ?.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_FRONT
        }.getOrDefault(false)
    }

    private const val SCENE = "NAVIGATION"
    /** The big card's name on the island ([BigCards]). */
    private const val CARD = "originisle_cat"
    private const val ROOM_WAIT_MS = 15_000L
    private const val KEY_FOOD = "cat_food"
    private const val KEY_PLAY = "cat_play"
    private const val KEY_LOVE = "cat_love"
    private const val KEY_CARE_AT = "cat_care_at"
}
