package com.originisle.android.cards

import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.Icon
import android.os.Process
import android.service.notification.StatusBarNotification
import android.view.View
import android.widget.RemoteViews
import androidx.core.app.NotificationCompat
import com.originisle.android.R
import com.originisle.android.island.OriginIslandConstants
import com.originisle.android.island.PlaygroundService
import com.originisle.android.service.IconCache

/**
 * A flight Google Wallet is following: a plane and the gate (or the flight) on the left of the
 * camera, on the right what Wallet itself puts first, else the time left, the gate or the hour.
 *
 * Wallet posts it as an Android 16 Live Update under the tag "FLIGHT", its progress moved along
 * every 15 minutes, with words written by Google ([FlightText]). Where the island draws our own
 * layouts ([BigCards]) the big card is a boarding pass: both airports and their hours, the plane
 * between them as far as the progress says, then the gate, terminal, boarding time and seat. What
 * Wallet doesn't say is left out; without the airports its own line is the headline.
 */
object FlightCard {

    private const val WALLET = "com.google.android.apps.walletnfcrel"
    private const val TAG_FLIGHT = "FLIGHT"
    /** Google's blue, light enough for the island's black. */
    private const val BLUE = 0xFF8AB4F8.toInt()
    private const val AMBER = 0xFFFFC15E.toInt()
    private const val RED = 0xFFFF6B5E.toInt()

    /** The last post of each flight, to draw it again when its big card opens; and what it showed. */
    private val last = HashMap<Int, Pair<StatusBarNotification, String>>()
    private val shownKey = HashMap<Int, String>()

    fun isFlight(sbn: StatusBarNotification): Boolean {
        val extras = sbn.notification.extras
        return isFlight(
            sbn.packageName, sbn.tag, extras.getInt(NotificationCompat.EXTRA_PROGRESS_MAX, 0) > 0,
            "${extras.str(NotificationCompat.EXTRA_TITLE)} ${extras.str(NotificationCompat.EXTRA_TEXT)}",
        )
    }

    /** The tag says so in any language; a pass being followed without it, its words. */
    internal fun isFlight(pkg: String, tag: String?, live: Boolean, text: String): Boolean =
        pkg == WALLET && text.isNotBlank() && (tag == TAG_FLIGHT || (live && FlightText.isAbout(text)))

    fun post(context: Context, sbn: StatusBarNotification, appLabel: String) {
        val n = sbn.notification
        val extras = n.extras
        val id = IconCache.castIdFor(sbn)

        val title = extras.str(NotificationCompat.EXTRA_TITLE).ifBlank { appLabel }
        val text = extras.str(NotificationCompat.EXTRA_TEXT).ifBlank { extras.str(NotificationCompat.EXTRA_BIG_TEXT) }
        val sub = extras.str(NotificationCompat.EXTRA_SUB_TEXT)
        val short = extras.str("android.shortCriticalText")
        val flight = FlightText.parse(listOf(title, text, sub, short).joinToString(" · "))
        val gate = flight.gate?.let { "Gate $it" }
        val right = short.ifBlank { headline(title, text, flight) }
        val pill = pill(title, right, flight)

        val appIcon = runCatching {
            Icon.createWithResource(sbn.packageName, context.packageManager.getApplicationInfo(sbn.packageName, 0).icon)
        }.getOrNull()
        n.smallIcon?.let { IconCache.activeSmallIcons[id] = it }

        val progress = extras.getInt(NotificationCompat.EXTRA_PROGRESS, 0)
        val progressMax = extras.getInt(NotificationCompat.EXTRA_PROGRESS_MAX, 0)
        val hasProgress = progressMax > 0 && !extras.getBoolean(NotificationCompat.EXTRA_PROGRESS_INDETERMINATE)
        val plane = Icon.createWithResource(context, R.drawable.ic_flight)
        val click = n.contentIntent ?: fallbackClickIntent(context, sbn.packageName)

        val intent = Intent(context, PlaygroundService::class.java).apply {
            action = PlaygroundService.ACTION_START
            putExtra("id", id)
            // Followed until Wallet takes it down.
            putExtra("is_ongoing", true)
            putExtra("oi_scene", "NAVIGATION")
            putExtra("title", title)
            putExtra("text", text.ifBlank { sub }.ifBlank { right }.ifBlank { appLabel })
            putExtra("subtext", right)
            putExtra("source_app", appLabel)
            putExtra("source_pkg", sbn.packageName)
            putExtra("icon_res", R.mipmap.ic_launcher_round)
            putExtra("when", n.`when`)
            putExtra("source_content_intent", click)
            putExtra("oi_left_icon", plane)
            putExtra("oi_large_icon", plane)
            if (pill.airports) {
                // Plain text on both sides, so the two codes look the same.
                putExtra("oi_left_content", pill.left)
                putExtra("oi_right_template", OriginIslandConstants.TEMPLATE_RIGHT_ISLAND_TEXT_ICON) // 4
                putExtra("oi_show_right_icon", false)
                putExtra("oi_right_content", pill.right)
                putExtra("status_chip_text", pill.right)
            } else if (right.isNotBlank()) {
                putExtra("oi_left_content", MessageCard.shortName(context, pill.left))
                putExtra("oi_right_template", OriginIslandConstants.TEMPLATE_RIGHT_ISLAND_CAPSULE_TEXT) // 6
                putExtra("oi_right_content", right)
                putExtra("status_chip_text", right)
            } else {
                putExtra("oi_left_content", "")
                putExtra("oi_right_template", OriginIslandConstants.TEMPLATE_RIGHT_ISLAND_TEXT_ICON) // 4
                putExtra("oi_show_right_icon", false)
                putExtra("oi_right_content", pill.left)
                putExtra("status_chip_text", pill.left)
            }
            if (hasProgress) {
                putExtra("oi_template", OriginIslandConstants.TEMPLATE_PROGRESS_VISUAL) // 2
                putExtra("show_progress", true)
                putExtra("progress", progress)
                putExtra("progress_max", progressMax)
                putExtra("oi_progress_indicator", plane)
                putExtra("oi_progress_color", String.format("#%08X", BLUE))
            } else {
                putExtra("oi_template", OriginIslandConstants.TEMPLATE_BASE) // 4
            }
        }
        if (BigCards.enabled(context)) {
            last[id] = sbn to appLabel
            val name = cardName(id)
            val watched = BigCards.watch(context, name, id) { ctx, open ->
                if (open) last[id]?.let { (s, label) -> shownKey.remove(id); post(ctx, s, label) }
            }
            val key = listOf(title, text, sub, right, progress, progressMax).joinToString("|")
            val redraw = shownKey.put(id, key) != key
            val card = bigCard(
                context, appLabel, appIcon, title, text.ifBlank { sub }, right.takeIf { it != gate && !it.startsWith("Terminal") }.orEmpty(), flight,
                if (hasProgress) progress.toFloat() / progressMax else null, click,
            )
            BigCards.dress(context, intent, name, card, BigCards.isOpen(context, name), watched, redraw)
        }
        context.startService(intent)
    }

    /**
     * What matters most now: the time left, the gate, the hour. Hours ahead there may be none of
     * them, nor any progress: "Boards at Terminal 3".
     */
    internal fun headline(title: String, text: String, flight: FlightText): String =
        listOf(title, text).firstNotNullOfOrNull { s -> RideCard.eta(s)?.takeIf { RideCard.minutes(it) != null } }
            ?: flight.gate?.let { "Gate $it" } ?: flight.clock ?: flight.terminal?.let { "Terminal $it" }.orEmpty()

    /** The closed pill's two sides; [airports] when they are where from and where to. */
    internal data class Pill(val left: String, val right: String, val airports: Boolean = false)

    /**
     * Both airports until there's something to act on (a time, a gate), then that, next to the gate
     * or where the flight goes. The terminal alone can wait for the big card.
     */
    internal fun pill(title: String, right: String, flight: FlightText): Pill {
        val from = flight.from
        val to = flight.to
        if (from != null && to != null && (right.isBlank() || right.startsWith("Terminal") || right == from || right == to)) {
            return Pill(from, to, airports = true)
        }
        // On its own: "Gate K21" doesn't fit on the left, and was cut to "Gate".
        val gate = flight.gate?.takeIf { it !in right }
        return Pill(gate ?: to ?: flight.number ?: title, right)
    }

    /** The flight's notification went: forget it. */
    fun forget(context: Context, id: Int) {
        if (last.remove(id) == null && !shownKey.containsKey(id)) return
        shownKey.remove(id)
        BigCards.unwatch(context, cardName(id))
    }

    private fun cardName(id: Int) = "originisle_flight_$id"

    private fun bigCard(
        context: Context, appLabel: String, appIcon: Icon?, title: String, text: String, right: String,
        flight: FlightText, done: Float?, click: PendingIntent,
    ) = RemoteViews(context.packageName, R.layout.island_card_flight).apply {
        appIcon?.let { setImageViewIcon(R.id.flight_app, it) }
        setTextViewText(R.id.flight_from, appLabel)
        setTextViewText(R.id.flight_number, flight.number.orEmpty())
        // With both airports they lead, and Wallet's line comes under them.
        val route = flight.route != null
        setViewVisibility(R.id.flight_route, if (route) View.VISIBLE else View.GONE)
        setViewVisibility(R.id.flight_head, if (route) View.GONE else View.VISIBLE)
        setViewVisibility(R.id.flight_status, if (route) View.VISIBLE else View.GONE)
        setTextViewText(R.id.flight_title, title)
        setTextViewText(R.id.flight_status, title)
        setTextViewText(R.id.flight_origin, flight.from.orEmpty())
        setTextViewText(R.id.flight_destination, flight.to.orEmpty())
        setTextViewText(R.id.flight_departs, flight.departs.orEmpty())
        setTextViewText(R.id.flight_arrives, flight.arrives.orEmpty())
        val hours = if (flight.departs == null && flight.arrives == null) View.GONE else View.VISIBLE
        setViewVisibility(R.id.flight_departs, hours)
        setViewVisibility(R.id.flight_arrives, hours)
        // Already in the title: once is enough.
        val aside = right.takeIf { it !in title }.orEmpty()
        setTextViewText(R.id.flight_right, aside)
        setViewVisibility(R.id.flight_right, if (aside.isBlank()) View.GONE else View.VISIBLE)
        setTextViewText(R.id.flight_text, text)
        setViewVisibility(R.id.flight_text, if (text == title || !FlightText.saysMore(text)) View.GONE else View.VISIBLE)
        val color = when (flight.trouble) {
            FlightText.Trouble.CANCELED -> RED
            FlightText.Trouble.DELAYED -> AMBER
            null -> BLUE
        }
        val said = if (flight.trouble == null) Color.WHITE else color
        setTextColor(R.id.flight_title, said)
        setTextColor(R.id.flight_status, said)
        val tint = ColorStateList.valueOf(color)
        // Between the airports the plane is always there: at the gate until there's progress.
        setProgressBar(R.id.flight_way, 1000, level(done ?: 0f, WAY_START), false)
        setColorStateList(R.id.flight_way, "setProgressTintList", tint)
        setProgressBar(R.id.flight_way_plane, 1000, level(done ?: 0f, WAY_START), false)
        setViewVisibility(R.id.flight_track, if (done != null && !route) View.VISIBLE else View.GONE)
        if (done != null) {
            setProgressBar(R.id.flight_bar, 1000, level(done, TRACK_START), false)
            setColorStateList(R.id.flight_bar, "setProgressTintList", tint)
            setColorStateList(R.id.flight_end, "setImageTintList", tint)
            setProgressBar(R.id.flight_plane, 1000, level(done, TRACK_START), false)
        }
        fun tile(box: Int, value: Int, what: String?) {
            setTextViewText(value, what.orEmpty())
            setViewVisibility(box, if (what == null) View.GONE else View.VISIBLE)
        }
        tile(R.id.flight_gate, R.id.flight_gate_value, flight.gate)
        tile(R.id.flight_terminal, R.id.flight_terminal_value, flight.terminal)
        tile(R.id.flight_boards, R.id.flight_boards_value, flight.boards)
        tile(R.id.flight_seat, R.id.flight_seat_value, flight.seat)
        val any = listOfNotNull(flight.gate, flight.terminal, flight.boards, flight.seat).isNotEmpty()
        setViewVisibility(R.id.flight_tiles, if (any) View.VISIBLE else View.GONE)
        setOnClickPendingIntent(R.id.flight_root, click)
    }

    /** The plane's own length on the track, and on the shorter one between the airports, of 1000. */
    private const val TRACK_START = 130
    private const val WAY_START = 260

    internal fun level(done: Float, start: Int): Int = start + ((1000 - start) * done.coerceIn(0f, 1f)).toInt()

    private fun android.os.Bundle.str(key: String) = getCharSequence(key)?.toString()?.trim().orEmpty()

    /** A made-up flight for the Home samples, fed through [post] like Wallet's. */
    fun demo(context: Context) {
        val app = context.applicationContext
        val n = Notification.Builder(app, "originisle_island_hi")
            .setSmallIcon(R.drawable.ic_alert)
            .setContentTitle("Boarding in 25 min")
            .setContentText("AF 1980 · CDG → FCO · Departs 12:40 · Arrives 14:55 · Terminal 2F · Gate K21 · Seat 14A")
            .setOngoing(true)
            .build()
        n.extras.putInt(NotificationCompat.EXTRA_PROGRESS, 45)
        n.extras.putInt(NotificationCompat.EXTRA_PROGRESS_MAX, 100)
        @Suppress("DEPRECATION")
        val sbn = StatusBarNotification(
            app.packageName, app.packageName, 40005, "sample", Process.myUid(),
            Process.myPid(), 0, n, Process.myUserHandle(), System.currentTimeMillis(),
        )
        post(app, sbn, "Origin Isle")
    }
}
