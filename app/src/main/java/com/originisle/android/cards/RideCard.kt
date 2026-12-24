package com.originisle.android.cards

import android.app.Notification
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.Icon
import android.os.Process
import android.service.notification.StatusBarNotification
import android.text.format.DateFormat
import android.view.View
import android.widget.RemoteViews
import androidx.core.app.NotificationCompat
import androidx.core.graphics.drawable.toBitmap
import com.originisle.android.R
import com.originisle.android.island.OriginIslandConstants
import com.originisle.android.island.PlaygroundService
import com.originisle.android.service.IconCache
import java.util.Date

/**
 * A ride (or a delivery) on its way: the app's logo and where the trip is at on the left of the
 * camera, the time left in a capsule on the right, and on the card the trip line with that time
 * big on the right — or the app's own progress track when it posts an Android 16 Live Update.
 *
 * Ride apps don't agree on how a trip notification looks. Bolt posts an Android 16 Live Update on
 * some builds and a custom-layout notification on others — not ongoing, no progress the listener
 * can read — which made every trip update look like a brand new message.
 *
 * Where the island draws our own layouts ([BigCards]) the big card has the trip line with the time
 * left large and the hour it ends, the address in full, and a car moving along the trip. Bolt's
 * custom layout does have a progress bar: it's read off the layout ([CustomViewText.track]).
 */
object RideCard {

    /** Ride-hailing and food delivery apps. */
    private val APPS = setOf(
        "ee.mtakso.client",            // Bolt
        "com.ubercab",                 // Uber
        "com.ubercab.eats",            // Uber Eats
        "com.heetch",                  // Heetch
        "taxi.android.client",         // FREENOW
        "me.lyft.android",             // Lyft
        "com.cabify.rider",            // Cabify
        "com.grabtaxi.passenger",      // Grab
        "com.careem.acma",             // Careem
        "sinet.startup.inDriver",      // inDrive
        "com.didiglobal.passenger",    // DiDi
        "ru.yandex.taxi",              // Yandex Go
        "com.deliveroo.orderapp",      // Deliveroo
    )

    /** The ones that bring food: no car on the big card's track. */
    private val DELIVERY = setOf("com.ubercab.eats", "com.deliveroo.orderapp")

    /** "23 min", "1 h 5 min", "2 hrs" — what's left of the trip. */
    private val DURATION = Regex(
        """(?i)\b(?:\d{1,2}\s?(?:h|hr|hrs|hours?|std)\.?\s?)?\d{1,3}\s?(?:min|mins|minutes?|minuten|minuti|minutos?)\b\.?""" +
            """|\b\d{1,2}\s?(?:h|hr|hrs|hours?)\b""",
    )

    /** The last post of each trip, to draw it again when its big card opens; and what it showed. */
    private val last = HashMap<Int, Pair<StatusBarNotification, String>>()
    private val shownKey = HashMap<Int, String>()

    /** "03:52", "3h52" — an arrival time, when there's no duration. */
    private val CLOCK = Regex("""\b(?:[01]?\d|2[0-3])[:h][0-5]\d\b""")

    /** "in", "dans"… left dangling once the time is cut out of "Dropoff in 23 min". */
    private val TRAILING_LINK = Regex(
        """(?i)[\s·•:,–-]+(?:in|dans|en|em|tra|fra|binnen|om|za|at|à|a|um|by|vers)?\s*$""",
    )

    /**
     * The trip notification itself, not the app's chat, promos or receipts: ongoing, a progress bar,
     * or one of the "live activity" channels Bolt posts its trip on.
     */
    fun isTrip(sbn: StatusBarNotification): Boolean {
        if (sbn.packageName !in APPS) return false
        val n = sbn.notification
        val extras = n.extras
        if (extras.getCharSequence(NotificationCompat.EXTRA_TITLE).isNullOrBlank()) return false
        if (NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(n) != null) return false
        return sbn.isOngoing ||
            extras.getInt(NotificationCompat.EXTRA_PROGRESS_MAX, 0) > 0 ||
            n.channelId.orEmpty().contains("live", ignoreCase = true)
    }

    fun post(context: Context, sbn: StatusBarNotification, appLabel: String) {
        val n = sbn.notification
        val extras = n.extras
        val id = IconCache.castIdFor(sbn)

        val title = extras.getCharSequence(NotificationCompat.EXTRA_TITLE)?.toString()?.trim().orEmpty()
            .ifBlank { appLabel }
        val text = extras.getCharSequence(NotificationCompat.EXTRA_TEXT)?.toString()?.trim().orEmpty()
            .ifBlank { extras.getCharSequence(NotificationCompat.EXTRA_BIG_TEXT)?.toString()?.trim().orEmpty() }
            .ifBlank { extras.getCharSequence(NotificationCompat.EXTRA_SUB_TEXT)?.toString()?.trim().orEmpty() }
        // Android 16's chip text is made for exactly this spot; otherwise find the time in the text.
        val shortCritical = extras.getCharSequence("android.shortCriticalText")?.toString()?.trim().orEmpty()
        val eta = shortCritical.ifBlank { eta(title) ?: eta(text).orEmpty() }
        // Left of the camera only fits a word or two, and vivo scrolls anything longer.
        val status = MessageCard.shortName(context, status(title, eta))

        val appIcon = runCatching {
            Icon.createWithResource(sbn.packageName, context.packageManager.getApplicationInfo(sbn.packageName, 0).icon)
        }.getOrNull()
        val large = when (val l = extras.get(NotificationCompat.EXTRA_LARGE_ICON)) {
            is Icon -> parcelSafeIcon(context, l)
            is Bitmap -> Icon.createWithBitmap(shrinkForIcon(l))
            else -> null
        }
        n.smallIcon?.let { IconCache.activeSmallIcons[id] = it }

        val progress = extras.getInt(NotificationCompat.EXTRA_PROGRESS, 0)
        val progressMax = extras.getInt(NotificationCompat.EXTRA_PROGRESS_MAX, 0)
        val liveUpdate = progressMax > 0 &&
            extras.getString(NotificationCompat.EXTRA_TEMPLATE) == "android.app.Notification\$ProgressStyle"

        val intent = Intent(context, PlaygroundService::class.java).apply {
            action = PlaygroundService.ACTION_START
            putExtra("id", id)
            // The trip is live until the app takes its notification down.
            putExtra("is_ongoing", true)
            putExtra("oi_scene", "NAVIGATION")
            putExtra("title", title)
            putExtra("text", text.ifBlank { eta }.ifBlank { appLabel })
            // Base card: the time left, big on the right, where the app's name used to be.
            putExtra("subtext", eta)
            putExtra("source_app", appLabel)
            putExtra("source_pkg", sbn.packageName)
            putExtra("icon_res", R.mipmap.ic_launcher_round)
            putExtra("when", n.`when`)
            putExtra("source_content_intent", n.contentIntent ?: fallbackClickIntent(context, sbn.packageName))
            appIcon?.let { putExtra("oi_left_icon", it) }
            (large ?: appIcon)?.let { putExtra("oi_large_icon", it) }

            if (eta.isNotBlank()) {
                putExtra("oi_left_content", status)
                putExtra("oi_right_template", OriginIslandConstants.TEMPLATE_RIGHT_ISLAND_CAPSULE_TEXT) // 6
                putExtra("oi_right_content", eta)
                putExtra("status_chip_text", eta)
            } else {
                // "Your driver has arrived": no time to show, so the line itself goes on the right.
                putExtra("oi_left_content", "")
                putExtra("oi_right_template", OriginIslandConstants.TEMPLATE_RIGHT_ISLAND_TEXT_ICON) // 4
                putExtra("oi_show_right_icon", false)
                putExtra("oi_right_content", title)
                putExtra("status_chip_text", title)
            }

            if (liveUpdate) {
                // The app's own track: its start/end icons, the car riding the bar.
                putExtra("oi_template", OriginIslandConstants.TEMPLATE_PROGRESS_VISUAL) // 2
                putExtra("show_progress", true)
                putExtra("progress", progress)
                putExtra("progress_max", progressMax)
                val nodes = listOfNotNull(
                    extras.getParcelable("android.progressStartIcon", Icon::class.java),
                    extras.getParcelable("android.progressEndIcon", Icon::class.java),
                )
                if (nodes.isNotEmpty()) putParcelableArrayListExtra("oi_progress_nodes", ArrayList(nodes))
                extras.getParcelable("android.progressTrackerIcon", Icon::class.java)
                    ?.let { putExtra("oi_progress_indicator", it) }
                GenericCard.segmentColor(extras)?.let { putExtra("oi_progress_color", it) }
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
            // A Live Update's progress or a standard bar's, else one in the app's own layout.
            val track = if (progressMax > 0 && !extras.getBoolean(NotificationCompat.EXTRA_PROGRESS_INDETERMINATE)) {
                val color = GenericCard.segmentColor(extras)?.let { runCatching { Color.parseColor(it) }.getOrNull() }
                CustomViewText.Track(progress, progressMax, color, null)
            } else {
                CustomViewText.track(context, n)
            }
            // The driver or the car. Not the app's logo, which the card has already.
            val picture = large ?: track?.picture?.let { d ->
                runCatching { Icon.createWithBitmap(shrinkForIcon(d.toBitmap(), 168)) }.getOrNull()
            }
            // Trip apps post often: the island redraws only when something on the card changed.
            val key = listOf(title, text, eta, track?.progress, track?.max, track?.color, picture != null).joinToString("|")
            val redraw = shownKey.put(id, key) != key
            val card = bigCard(
                context, appLabel, appIcon, picture, if (eta.isNotBlank()) status(title, eta) else title,
                text, eta, arrival(context, eta, sbn.postTime), track,
                car = sbn.packageName !in DELIVERY && sbn.id != DEMO_DELIVERY,
                n.contentIntent ?: fallbackClickIntent(context, sbn.packageName),
            )
            BigCards.dress(context, intent, name, card, BigCards.isOpen(context, name), watched, redraw)
        }
        context.startService(intent)
    }

    /** The trip's notification went: forget it. */
    fun forget(context: Context, id: Int) {
        if (last.remove(id) == null && !shownKey.containsKey(id)) return
        shownKey.remove(id)
        BigCards.unwatch(context, cardName(id))
    }

    private fun cardName(id: Int) = "originisle_ride_$id"

    private fun bigCard(
        context: Context, appLabel: String, appIcon: Icon?, picture: Icon?, title: String, text: String,
        eta: String, arrival: String, track: CustomViewText.Track?, car: Boolean, click: android.app.PendingIntent,
    ) = RemoteViews(context.packageName, R.layout.island_card_ride).apply {
        appIcon?.let { setImageViewIcon(R.id.ride_app, it) }
        setTextViewText(R.id.ride_from, appLabel)
        if (picture != null) setImageViewIcon(R.id.ride_pic, picture)
        setViewVisibility(R.id.ride_pic, if (picture != null) View.VISIBLE else View.GONE)
        setTextViewText(R.id.ride_title, title)
        setTextViewText(R.id.ride_text, text.takeIf { it != title }.orEmpty())
        setViewVisibility(R.id.ride_text, if (text.isBlank() || text == title) View.GONE else View.VISIBLE)
        setTextViewText(R.id.ride_eta, eta)
        setViewVisibility(R.id.ride_eta, if (eta.isBlank()) View.GONE else View.VISIBLE)
        setTextViewText(R.id.ride_arrival, arrival)
        setViewVisibility(R.id.ride_track, if (track != null) View.VISIBLE else View.GONE)
        if (track != null) {
            val at = trackLevel(track.progress, track.max, car)
            val color = ColorStateList.valueOf(track.color ?: Color.WHITE)
            setProgressBar(R.id.ride_bar, TRACK_MAX, at, false)
            setColorStateList(R.id.ride_bar, "setProgressTintList", color)
            setColorStateList(R.id.ride_end, "setImageTintList", color)
            setProgressBar(R.id.ride_car, TRACK_MAX, at, false)
            setViewVisibility(R.id.ride_car, if (car) View.VISIBLE else View.GONE)
        }
        setOnClickPendingIntent(R.id.ride_root, click)
    }

    /** The delivery sample's notification id. */
    private const val DEMO_DELIVERY = 40003

    private const val TRACK_MAX = 1000
    /** The car's own length on the track: where its nose is before it has moved. */
    private const val TRACK_START = 150

    /** Where on the big card's track the trip is. A [car] starts whole; without one, the plain share. */
    internal fun trackLevel(progress: Int, max: Int, car: Boolean): Int {
        val start = if (car) TRACK_START else 0
        return start + ((TRACK_MAX - start) * progress.coerceIn(0, max).toLong() / max.coerceAtLeast(1)).toInt()
    }

    /** "1 h 5 min" -> 65; null for a clock time or no time. */
    internal fun minutes(eta: String): Int? {
        if (!DURATION.matches(eta)) return null
        val n = Regex("""\d+""").findAll(eta).map { it.value.toInt() }.toList()
        return if (n.size == 2) n[0] * 60 + n[1] else if (Regex("""(?i)\dh|\d\s?h""").containsMatchIn(eta)) n[0] * 60 else n[0]
    }

    /** "~20:47": the hour it is when what's left has passed, counted from when the app said so. */
    private fun arrival(context: Context, eta: String, postedAt: Long): String {
        val left = minutes(eta) ?: return ""
        return "~" + DateFormat.getTimeFormat(context).format(Date(postedAt + left * 60_000L))
    }

    /** "Dropoff in 23 min" -> "23 min"; "Arriving at 03:52" -> "03:52"; null when there's no time. */
    internal fun eta(s: String): String? =
        (DURATION.find(s) ?: CLOCK.find(s))?.value?.trim()?.removeSuffix(".")

    /** "Dropoff in 23 min" -> "Dropoff": the line with its time taken out, for the left of the pill. */
    internal fun status(title: String, eta: String): String {
        if (eta.isBlank()) return title
        val at = title.indexOf(eta)
        if (at < 0) return title
        val before = title.substring(0, at).replace(TRAILING_LINK, "").trim()
        return before.ifBlank { title.substring(at + eta.length).replace(TRAILING_LINK, "").trim() }
            .ifBlank { title }
    }

    // --- samples ----------------------------------------------------------------------------

    /**
     * A made-up trip for the Home samples, fed through [post] like a real one: a ride with the
     * app's progress (an Android 16 Live Update), or a [delivery] with a standard progress bar.
     */
    fun demo(context: Context, delivery: Boolean) {
        val app = context.applicationContext
        val n = Notification.Builder(app, "originisle_island_hi")
            .setSmallIcon(R.drawable.ic_alert)
            .setContentTitle(if (delivery) "Courier on the way · 12 min" else "Driver arriving in 3 min")
            .setContentText(if (delivery) "Your order from Le Petit Bistro" else "Grey Toyota Prius · AB-123-CD")
            .setLargeIcon(demoPicture(if (delivery) "🛵" else "🚗"))
            .setOngoing(true)
            .build()
        if (!delivery) {
            n.extras.putInt(NotificationCompat.EXTRA_PROGRESS, 70)
            n.extras.putInt(NotificationCompat.EXTRA_PROGRESS_MAX, 100)
            n.extras.putString(NotificationCompat.EXTRA_TEMPLATE, "android.app.Notification\$ProgressStyle")
        } else {
            n.extras.putInt(NotificationCompat.EXTRA_PROGRESS, 40)
            n.extras.putInt(NotificationCompat.EXTRA_PROGRESS_MAX, 100)
        }
        @Suppress("DEPRECATION")
        val sbn = StatusBarNotification(
            app.packageName, app.packageName, if (delivery) DEMO_DELIVERY else 40004, "sample", Process.myUid(),
            Process.myPid(), 0, n, Process.myUserHandle(), System.currentTimeMillis(),
        )
        post(app, sbn, "Origin Isle")
    }

    private fun demoPicture(emoji: String): Bitmap {
        val size = 144
        val b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.color = 0xFF2C2C2E.toInt()
        c.drawRoundRect(RectF(0f, 0f, size.toFloat(), size.toFloat()), 28f, 28f, p)
        p.textSize = size * 0.6f
        p.textAlign = Paint.Align.CENTER
        c.drawText(emoji, size / 2f, size / 2f - (p.descent() + p.ascent()) / 2, p)
        return b
    }
}
