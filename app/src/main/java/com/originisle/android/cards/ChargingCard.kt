package com.originisle.android.cards

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.BatteryManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.View
import android.widget.RemoteViews
import com.originisle.android.R
import com.originisle.android.island.OriginIslandConstants
import com.originisle.android.island.PlaygroundService
import com.originisle.android.ui.PREFS_NAME

/**
 * Charging card: plug in and the island shows the battery level as a green ring with the time left
 * until full, then gets out of the way a few seconds later — or stays up for the whole charge when
 * "Keep while charging" is on. Reaching 100% while still plugged in shows a brief "Fully charged".
 *
 * Where the island draws our own layouts ([BigCards]) the big card shows the level large, a
 * battery bar and the time until full; open, it stays until a tap outside it, then goes like the
 * brief card (or stays as the pill while charging, with "keep").
 *
 * Driven by ACTION_BATTERY_CHANGED, registered by the notification listener (which is what keeps
 * our process alive anyway); nothing here needs a permission.
 */
object ChargingCard {

    /** Fixed cast id, outside the notification (20000-29999), match (30000-34999) and sample (40000+) bands. */
    const val ID = 35001

    private const val BRIEF_MS = 6000L
    /** Folded after the user had it open: the pill goes this much later. */
    private const val FOLDED_MS = 4000L
    private const val TIMEOUT_SLACK_MS = 1000L
    /** The big card's name on the island ([BigCards]). */
    private const val CARD = "originisle_charging"
    private const val GREEN = "#FF34C759"
    private const val GREEN_TRACK = "#4C34C759"

    private val handler = Handler(Looper.getMainLooper())

    /** null until the first broadcast after (re)registering, which is a baseline, not a plug-in. */
    private var plugged: Boolean? = null
    private var lastLevel = -1
    private var showing = false
    private var announcedFull = false

    private var hideTask: Runnable? = null
    /** What the card shows, to draw it again when the big card opens or folds. */
    private var shownLevel = -1
    private var shownFull = false
    /** The big card was open and folded: brief, the pill goes soon. */
    private var folded = false
    /** When the brief card goes (elapsedRealtime); 0 while it stays. A level redraw keeps it. */
    private var hideAt = 0L

    fun onBatteryChanged(context: Context, intent: Intent) {
        val app = context.applicationContext
        val prefs = app.getSharedPreferences(PREFS_NAME, 0)
        val enabled = prefs.getBoolean("cast_notifications", false) && prefs.getBoolean("cast_charging", true)
        val keep = prefs.getBoolean("cast_charging_keep", false)

        val nowPlugged = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, 0) * 100 / scale
        val full = level >= 100 ||
            intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1) == BatteryManager.BATTERY_STATUS_FULL
        val was = plugged
        plugged = nowPlugged

        if (!enabled) {
            if (showing) hide(app)
        } else if (!nowPlugged) {
            announcedFull = false
            if (showing) hide(app)
        } else if (was == false) {
            // Just plugged in.
            announcedFull = full
            show(app, level, full, glow = true, arriving = true)
        } else if (was == null) {
            // Baseline after a (re)connect while already plugged in: only "keep" puts a card up.
            announcedFull = full
            if (keep) show(app, level, full, glow = false)
        } else if (full && !announcedFull) {
            announcedFull = true
            show(app, level, full = true, glow = true, arriving = true)
        } else if (showing && level != lastLevel) {
            show(app, level, full, glow = false)
        }
        lastLevel = level
    }

    /**
     * Put the card up ([arriving]: plugged in, or full) or draw it again. Brief, it goes after a
     * moment, the system's timeout included (vivo may have frozen the app by then); kept, it stays.
     * [retime]: the big card opened or folded, so the card's time starts over; a plain redraw (the
     * level moved) keeps the time it had.
     */
    private fun show(
        context: Context, level: Int, full: Boolean, glow: Boolean, arriving: Boolean = false, retime: Boolean = arriving,
    ) {
        showing = true
        shownLevel = level
        shownFull = full
        val keep = context.getSharedPreferences(PREFS_NAME, 0).getBoolean("cast_charging_keep", false)
        val big = BigCards.enabled(context)
        if (arriving) {
            folded = false
            BigCards.sync(context)
        }
        val watched = big && BigCards.watch(context, CARD, ID, ::islandChanged)
        val isOpen = big && BigCards.isOpen(context, CARD)
        val open = isOpen || (big && arriving && BigCards.popsOpen(context))
        val now = SystemClock.elapsedRealtime()
        hideAt = when {
            keep -> 0L
            !retime && hideAt > 0 -> hideAt
            folded -> now + FOLDED_MS
            isOpen -> now + BigCards.OPEN_BACKSTOP_MS
            else -> now + BRIEF_MS
        }
        val hideMs = if (hideAt > 0) (hideAt - now).coerceAtLeast(0) else 0L
        val systemMs = if (hideAt > 0 && open && watched) BigCards.OPEN_BACKSTOP_MS else hideMs
        val remaining = if (full) -1L
        else context.getSystemService(BatteryManager::class.java)?.computeChargeTimeRemaining() ?: -1L
        val title = if (full) "Fully charged" else "Charging"
        // The ring beside the text already says "N%".
        val text = if (remaining > 0) "${formatRemaining(remaining)} until full" else "$level%"
        val bolt = Icon.createWithResource(context, R.drawable.ic_charging)
        val click = PendingIntent.getActivity(
            context, ID, Intent(Intent.ACTION_POWER_USAGE_SUMMARY).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        val intent = Intent(context, PlaygroundService::class.java).apply {
            action = PlaygroundService.ACTION_START
            putExtra("id", ID)
            // Live: our own timers decide when it goes, not the "Hide after" setting.
            putExtra("is_ongoing", true)
            putExtra("oi_scene", "NAVIGATION")
            putExtra("oi_template", OriginIslandConstants.TEMPLATE_BASE) // 4
            putExtra("title", title)
            putExtra("text", text)
            // Pill: the bolt left of the camera, the level in green right of it (#12). The ring
            // moves to the card, beside the text, like the earbuds card.
            putExtra("oi_left_content", "")
            putExtra("oi_left_icon", bolt)
            putExtra("oi_right_template", OriginIslandConstants.TEMPLATE_RIGHT_ISLAND_TEXT_ICON) // 4
            putExtra("oi_show_right_icon", false)
            putExtra("oi_right_content", "$level%")
            putExtra("status_chip_text", "$level%")
            putExtra("oi_card_ring", level)
            putExtra("oi_large_icon", bolt)
            putExtra("icon_res", R.drawable.ic_charging)
            putExtra("oi_fg_color", GREEN)
            putExtra("oi_bg_color", GREEN_TRACK)
            if (glow) {
                putExtra("oi_light_color", GREEN)
                putExtra("oi_force_show", true)
            }
            putExtra("click_resp", click)
            if (systemMs > 0) putExtra("oi_timeout_ms", systemMs + TIMEOUT_SLACK_MS)
            if (big) {
                BigCards.dress(context, this, CARD, bigCard(context, level, full, remaining, click), open, watched)
            }
        }
        context.startService(intent)
        if (hideAt > 0) hideIn(context, hideMs) else cancelHide()
    }

    private fun bigCard(context: Context, level: Int, full: Boolean, remaining: Long, click: PendingIntent) =
        RemoteViews(context.packageName, R.layout.island_card_charging).apply {
            setTextViewText(R.id.ch_status, if (full) "Fully charged" else "Charging")
            setTextViewText(
                R.id.ch_time,
                when {
                    full -> "Ready to unplug"
                    remaining > 0 -> "${formatRemaining(remaining)} until full"
                    else -> "Plugged in"
                },
            )
            setTextViewText(R.id.ch_level, "$level%")
            setProgressBar(R.id.ch_bar, 100, level.coerceIn(0, 100), false)
            setViewVisibility(R.id.ch_bar, View.VISIBLE)
            setOnClickPendingIntent(R.id.ch_root, click)
        }

    /** The big card opened (tap on the pill) or folded: draw it again to keep it, or let it go. */
    private fun islandChanged(context: Context, open: Boolean) {
        if (!showing) return
        folded = !open
        show(context, shownLevel, shownFull, glow = false, retime = true)
    }

    private fun hideIn(context: Context, ms: Long) {
        cancelHide()
        hideTask = Runnable { hide(context) }.also { handler.postDelayed(it, ms) }
    }

    private fun cancelHide() {
        hideTask?.let(handler::removeCallbacks)
        hideTask = null
    }

    private fun hide(context: Context) {
        cancelHide()
        hideAt = 0L
        showing = false
        folded = false
        BigCards.unwatch(context, CARD)
        context.startService(
            Intent(context, PlaygroundService::class.java)
                .setAction(PlaygroundService.ACTION_CANCEL)
                .putExtra("id", ID)
                .putExtra("oi_scene", "NAVIGATION"),
        )
    }

    /** Settings changed: take a card down that's no longer wanted, or put one up for "keep". */
    fun onSettingsChanged(context: Context) {
        val app = context.applicationContext
        val prefs = app.getSharedPreferences(PREFS_NAME, 0)
        val enabled = prefs.getBoolean("cast_notifications", false) && prefs.getBoolean("cast_charging", true)
        val keep = prefs.getBoolean("cast_charging_keep", false)
        when {
            showing && (!enabled || !keep) -> hide(app)
            !showing && enabled && keep && plugged == true -> show(app, lastLevel, lastLevel >= 100, glow = false)
        }
    }

    /** The in-app sample: just plugged in at 64%. */
    fun demo(context: Context) {
        show(context.applicationContext, 64, full = false, glow = true, arriving = true)
    }

    /** 4_800_000 -> "1 h 20 min", 2_100_000 -> "35 min". */
    private fun formatRemaining(ms: Long): String {
        val totalMin = ((ms + 59_999) / 60_000).toInt()
        val h = totalMin / 60
        val m = totalMin % 60
        return when {
            h == 0 -> "$m min"
            m == 0 -> "$h h"
            else -> "$h h $m min"
        }
    }
}
