package com.originisle.android.cards

import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.drawable.Icon
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Process
import android.os.SystemClock
import android.service.notification.StatusBarNotification
import android.text.format.DateUtils
import android.view.View
import android.widget.RemoteViews
import androidx.core.app.NotificationCompat
import com.originisle.android.R
import com.originisle.android.island.OriginIslandConstants
import com.originisle.android.island.PlaygroundService
import com.originisle.android.service.IconCache
import com.originisle.android.service.MediaControlReceiver
import kotlin.math.abs

/**
 * Casts an active media session (music, podcasts, video) as a card with play-pause — plus prev/next
 * when the session actually supports skipping — wired back to the source app through
 * [MediaControlReceiver].
 *
 * Where the island draws our own layouts ([BigCards]) the big card, on a tap of the pill, has the
 * album art, the track, the time (ticking by itself) and previous / play-pause / next. It never
 * opens by itself: the listener posts every second, and a track change isn't news.
 */
object MediaCard {

    /** The latest post of each card, to draw it again open when its pill is tapped. */
    private val last = HashMap<Int, Pair<StatusBarNotification, MediaController>>()
    /** What each big card last showed: posted every second, it's only redrawn when this changes. */
    private val shownKey = HashMap<Int, String>()

    private fun cardName(id: Int) = "originisle_media_$id"

    /** The source notification is gone: so is its card. */
    fun forget(context: Context, id: Int) {
        last.remove(id)
        shownKey.remove(id)
        BigCards.unwatch(context, cardName(id))
    }

    fun post(context: Context, sbn: StatusBarNotification, controller: MediaController) {
        val id = IconCache.castIdFor(sbn)
        val n = sbn.notification
        IconCache.activeControllers[id] = controller
        last[id] = sbn to controller

        val md = controller.metadata
        val track = md?.getString(MediaMetadata.METADATA_KEY_TITLE)?.trim().orEmpty()
            .ifBlank { extrasTitle(sbn) }
            .ifBlank { appLabel(context, sbn.packageName) }

        val artist = md?.getString(MediaMetadata.METADATA_KEY_ARTIST)?.trim().orEmpty()
            .ifBlank { "Now playing" }
        // Some apps/browsers never report a PlaybackState at all (playbackState == null), which made
        // the wave never show for them even while actually playing. Treat missing state as "trust the
        // notification's own ongoing flag" instead of defaulting to false. Buffering/connecting also
        // count as playing — otherwise the wave flickers to the paused icon on every buffer stall.
        val playbackStateValue = controller.playbackState?.state
        val playing = when (playbackStateValue) {
            PlaybackState.STATE_PLAYING, PlaybackState.STATE_BUFFERING,
            PlaybackState.STATE_FAST_FORWARDING, PlaybackState.STATE_REWINDING,
            PlaybackState.STATE_SKIPPING_TO_NEXT, PlaybackState.STATE_SKIPPING_TO_PREVIOUS,
            PlaybackState.STATE_CONNECTING,
            -> true
            null -> sbn.isOngoing
            else -> false
        }

        n.smallIcon?.let { IconCache.activeSmallIcons[id] = it }
        val albumArt: Bitmap? = (md?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
            ?: md?.getBitmap(MediaMetadata.METADATA_KEY_ART))?.let(::shrinkForIcon)
        albumArt?.let { IconCache.activeLargeBitmaps[id] = it }
        val waveColors = waveColorsFrom(albumArt)

        val showChrono = n.extras.getBoolean(NotificationCompat.EXTRA_SHOW_CHRONOMETER, false)
        val chip = if (showChrono && n.`when` > 0) {
            formatElapsed(abs(System.currentTimeMillis() - n.`when`) / 1000)
        } else if (playing) {
            "Playing"
        } else {
            // Paused pill is icon-only — no "Paused" text, no source-app icon standing in for it.
            // A single space, not "": OriginIslandBuilder's capsule content is always populated
            // unconditionally, and a genuinely empty value risks the same silent-rejection behaviour
            // documented for empty notification title/text (already worked around elsewhere in
            // OriginIslandBuilder's template-4 path the same way).
            " "
        }

        fun mediaAction(action: String) = PendingIntent.getBroadcast(
            context, (id.toString() + action).hashCode(),
            Intent(action).setPackage(context.packageName)
                .putExtra("cast_id", id)
                .putExtra(MediaControlReceiver.EXTRA_TOKEN, controller.sessionToken),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        fun findSourceAction(titleKeywords: List<String>): PendingIntent? =
            n.actions?.firstOrNull { a ->
                val title = a.title?.toString()?.lowercase().orEmpty()
                titleKeywords.any { title.contains(it) }
            }?.actionIntent

        val prevSourceAction = findSourceAction(listOf("previous", "skip back", "rewind"))
        val nextSourceAction = findSourceAction(listOf("next", "skip forward", "fast forward"))
        val sessionActions = controller.playbackState?.actions ?: 0L
        val hasPrev = prevSourceAction != null || (sessionActions and PlaybackState.ACTION_SKIP_TO_PREVIOUS) != 0L
        val hasNext = nextSourceAction != null || (sessionActions and PlaybackState.ACTION_SKIP_TO_NEXT) != 0L

        val prevIntent = if (hasPrev) prevSourceAction ?: mediaAction(MediaControlReceiver.ACTION_PREV) else null
        val nextIntent = if (hasNext) nextSourceAction ?: mediaAction(MediaControlReceiver.ACTION_NEXT) else null
        val contentIntent = n.contentIntent ?: fallbackClickIntent(context, sbn.packageName)

        val actions = arrayListOf<Notification.Action>()
        if (hasPrev) {
            actions.add(
                makeAction(context, R.drawable.ic_media_prev, prevSourceAction ?: mediaAction(MediaControlReceiver.ACTION_PREV)),
            )
        }
        actions.add(
            makeAction(
                context,
                if (playing) R.drawable.ic_media_pause else R.drawable.ic_media_play,
                mediaAction(MediaControlReceiver.ACTION_PLAY_PAUSE),
            ),
        )
        if (hasNext) {
            actions.add(
                makeAction(context, R.drawable.ic_media_next, nextSourceAction ?: mediaAction(MediaControlReceiver.ACTION_NEXT)),
            )
        }

        val intent = Intent(context, PlaygroundService::class.java).apply {
            action = PlaygroundService.ACTION_START
            putExtra("id", id)
            putExtra("is_ongoing", true)

            putExtra("oi_scene", "NAVIGATION")
            putExtra("title", track)
            putExtra("text", artist)
            putExtra("source_pkg", sbn.packageName)
            putExtra("oi_left_content", if (albumArt != null) "" else track)

            putExtra("status_chip_text", chip)

            albumArt?.let { putExtra("oi_left_icon", Icon.createWithBitmap(it)) }
            putExtra("icon_res", R.drawable.ic_media_play)
            putExtra("oi_template", OriginIslandConstants.TEMPLATE_BUTTONS)
            putExtra("oi_bg_color", "#FF262626")
            putExtra("oi_fg_color", "#FFFFFFFF")
            // Lockscreen visibility is decided globally by the "Live card on lockscreen" setting in
            // PlaygroundService, not per-card — no oi_displays override needed here anymore.
            if (playing) {
                putExtra("oi_right_template", OriginIslandConstants.TEMPLATE_RIGHT_ISLAND_WAVE)
                // Test: waveState=2 rendered a static (non-animated) wave shape. Trying 1 now that real
                // colours are actually wired in — never tested that combination before.
                putExtra("oi_wave_state", 1)
                if (waveColors.isNotEmpty()) {
                    putStringArrayListExtra("oi_wave_color_list", ArrayList(waveColors))
                }
            } else {
                putExtra("oi_right_template", OriginIslandConstants.TEMPLATE_RIGHT_ISLAND_TEXT_ICON)
                // Explicit pause-bars icon instead of falling back to the source app's small icon
                // (which for some apps IS a speaker glyph — confusing next to "no text").
                putExtra("oi_right_icon", Icon.createWithResource(context, R.drawable.ic_media_pause))
                putExtra("oi_show_right_icon", true)
            }

            putParcelableArrayListExtra("actions", actions)
            putExtra("source_content_intent", contentIntent)

            if (BigCards.enabled(context)) {
                val name = cardName(id)
                val watched = BigCards.watch(context, name, id) { ctx, open ->
                    // Tapped open: draw it now, open, rather than at the next poll.
                    if (open) last[id]?.let { (s, c) -> shownKey.remove(id); post(ctx, s, c) }
                }
                val state = controller.playbackState
                val duration = md?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L
                val now = SystemClock.elapsedRealtime()
                val position = when {
                    state == null || state.position < 0 -> -1L
                    playing && state.state == PlaybackState.STATE_PLAYING ->
                        state.position + ((now - state.lastPositionUpdateTime) * state.playbackSpeed).toLong()
                    else -> state.position
                }
                // Playing at speed 1 this stays put between seeks; paused, the position does.
                val timeKey = when {
                    position < 0 -> "-"
                    playing && state?.state == PlaybackState.STATE_PLAYING && state.playbackSpeed == 1f ->
                        "p${(state.lastPositionUpdateTime - state.position) / 1000}"
                    else -> "s${position / 1000}"
                }
                val key = listOf(track, artist, playing, hasPrev, hasNext, albumArt?.generationId, timeKey, duration)
                    .joinToString("|")
                val redraw = shownKey.put(id, key) != key
                val views = bigCard(
                    context, sbn.packageName, track, artist, albumArt, playing, position, duration,
                    prevIntent, mediaAction(MediaControlReceiver.ACTION_PLAY_PAUSE), nextIntent, contentIntent,
                )
                BigCards.dress(context, this, name, views, BigCards.isOpen(context, name), watched, redraw)
            }
        }
        context.startService(intent)
    }

    private fun bigCard(
        context: Context, pkg: String, track: String, artist: String, art: Bitmap?, playing: Boolean,
        position: Long, duration: Long,
        prev: PendingIntent?, playPause: PendingIntent, next: PendingIntent?, open: PendingIntent,
    ) = RemoteViews(context.packageName, R.layout.island_card_media).apply {
        val appIcon = runCatching {
            Icon.createWithResource(pkg, context.packageManager.getApplicationInfo(pkg, 0).icon)
        }.getOrNull()
        when {
            art != null -> setImageViewBitmap(R.id.md_art, art)
            appIcon != null -> setImageViewIcon(R.id.md_art, appIcon)
            else -> setImageViewResource(R.id.md_art, R.drawable.ic_media_placeholder)
        }
        if (art != null && appIcon != null) setImageViewIcon(R.id.md_app, appIcon)
        setViewVisibility(R.id.md_app, if (art != null && appIcon != null) View.VISIBLE else View.GONE)
        setTextViewText(R.id.md_title, track)
        setTextViewText(R.id.md_artist, artist)
        if (position >= 0) {
            setViewVisibility(R.id.md_time_row, View.VISIBLE)
            // Ticks by itself while playing: no redraw every second.
            setChronometer(R.id.md_elapsed, SystemClock.elapsedRealtime() - position, null, playing)
            setTextViewText(R.id.md_duration, if (duration > 0) " / ${formatTime(duration)}" else "")
        } else {
            setViewVisibility(R.id.md_time_row, View.GONE)
        }
        setImageViewResource(R.id.md_play, if (playing) R.drawable.ic_media_pause else R.drawable.ic_media_play)
        setInt(R.id.md_play, "setColorFilter", Color.BLACK)
        setOnClickPendingIntent(R.id.md_play, playPause)
        // Hidden, not gone: play / pause stays in the middle.
        setViewVisibility(R.id.md_prev, if (prev != null) View.VISIBLE else View.INVISIBLE)
        setViewVisibility(R.id.md_next, if (next != null) View.VISIBLE else View.INVISIBLE)
        prev?.let { setOnClickPendingIntent(R.id.md_prev, it) }
        next?.let { setOnClickPendingIntent(R.id.md_next, it) }
        setOnClickPendingIntent(R.id.md_root, open)
    }

    /** 214_000 -> "03:34", 3_725_000 -> "1:02:05": the way the Chronometer beside it counts. */
    private fun formatTime(ms: Long): String = DateUtils.formatElapsedTime(ms / 1000)

    // --- the in-app sample ------------------------------------------------------------------

    private var demoSession: MediaSession? = null
    private var demoTrack = 0
    private val DEMO_TRACKS = listOf(
        Triple("Midnight Drive", "The Islanders", 214_000L),
        Triple("Orange Skies", "Coastline", 187_000L),
    )

    /**
     * The in-app sample: a silent media session of our own, so the card can be tried without
     * playing anything. Its buttons work: play / pause, previous, next.
     */
    fun demo(context: Context) {
        val app = context.applicationContext
        val session = demoSession ?: MediaSession(app, "OriginIsleSample").also { s ->
            demoSession = s
            s.setCallback(object : MediaSession.Callback() {
                override fun onPlay() = demoState(app, playing = true)
                override fun onPause() = demoState(app, playing = false)
                override fun onSkipToNext() = demoSkip(app, +1)
                override fun onSkipToPrevious() = demoSkip(app, -1)
            })
        }
        // Never active: an active session would take the headphones' play / pause from the real
        // player. The card's buttons reach it all the same, through its token.
        demoTrack = 0
        demoMetadata(session)
        demoState(app, playing = true, position = 63_000L)
    }

    private fun demoSkip(app: Context, by: Int) {
        val session = demoSession ?: return
        demoTrack = (demoTrack + by + DEMO_TRACKS.size) % DEMO_TRACKS.size
        demoMetadata(session)
        demoState(app, playing = true, position = 0L)
    }

    private fun demoMetadata(session: MediaSession) {
        val (title, artist, duration) = DEMO_TRACKS[demoTrack]
        session.setMetadata(
            MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, title)
                .putString(MediaMetadata.METADATA_KEY_ARTIST, artist)
                .putLong(MediaMetadata.METADATA_KEY_DURATION, duration)
                .putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, demoArt(demoTrack))
                .build(),
        )
    }

    private fun demoState(app: Context, playing: Boolean, position: Long? = null) {
        val session = demoSession ?: return
        val now = SystemClock.elapsedRealtime()
        val pos = position ?: session.controller.playbackState?.let {
            if (it.state == PlaybackState.STATE_PLAYING) it.position + (now - it.lastPositionUpdateTime) else it.position
        } ?: 0L
        session.setPlaybackState(
            PlaybackState.Builder()
                .setActions(
                    PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or
                        PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS,
                )
                .setState(if (playing) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED, pos, 1f, now)
                .build(),
        )
        val n = Notification.Builder(app, "originisle_island_hi")
            .setSmallIcon(R.drawable.ic_media_play)
            .setContentTitle(DEMO_TRACKS[demoTrack].first)
            .setOngoing(playing)
            .build()
        @Suppress("DEPRECATION")
        val sbn = StatusBarNotification(
            app.packageName, app.packageName, DEMO_ID, "sample", Process.myUid(), Process.myPid(), 0, n,
            Process.myUserHandle(), System.currentTimeMillis(),
        )
        post(app, sbn, session.controller)
    }

    private const val DEMO_ID = 40091

    /** A gradient square standing in for album art. */
    private fun demoArt(track: Int): Bitmap {
        val size = 192
        val colors = if (track == 0) intArrayOf(0xFFFF8A3D.toInt(), 0xFF8E2DE2.toInt())
        else intArrayOf(0xFF00C6FF.toInt(), 0xFF0072FF.toInt())
        return Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888).also { b ->
            Canvas(b).drawRect(
                0f, 0f, size.toFloat(), size.toFloat(),
                Paint().apply { shader = LinearGradient(0f, 0f, size.toFloat(), size.toFloat(), colors[0], colors[1], Shader.TileMode.CLAMP) },
            )
        }
    }

    private fun extrasTitle(sbn: StatusBarNotification): String =
        sbn.notification.extras.getCharSequence(NotificationCompat.EXTRA_TITLE)?.toString()?.trim().orEmpty()

    private fun appLabel(context: Context, pkg: String): String = runCatching {
        context.packageManager.getApplicationLabel(context.packageManager.getApplicationInfo(pkg, 0)).toString()
    }.getOrDefault(pkg)

    private fun makeAction(context: Context, iconRes: Int, pi: PendingIntent): Notification.Action =
        Notification.Action.Builder(Icon.createWithResource(context, iconRes), "", pi).build()

    /**
     * Sample a few points across the album art to get a small palette for the wave visualiser
     * (island.superx.rightInfo.waveColor), instead of the single flat colour OriginIslandBuilder
     * falls back to when no list is supplied. No Palette dependency — just direct pixel sampling.
     */
    private fun waveColorsFrom(bitmap: Bitmap?): List<String> {
        // Bitmap.getPixel() throws IllegalStateException on a hardware-backed bitmap
        // (Bitmap.Config.HARDWARE), which shrinkForIcon() can hand back unchanged for anything
        // already under its size cap. That exception must never escape and take the whole post()
        // down with it — this is a cosmetic add-on, not something worth losing the card update over.
        if (bitmap == null || bitmap.width == 0 || bitmap.height == 0) return emptyList()
        if (bitmap.config == Bitmap.Config.HARDWARE) return emptyList()
        return runCatching {
            val w = bitmap.width
            val h = bitmap.height
            listOf(0.25f to 0.5f, 0.5f to 0.3f, 0.75f to 0.5f).map { (fx, fy) ->
                val x = (fx * (w - 1)).toInt().coerceIn(0, w - 1)
                val y = (fy * (h - 1)).toInt().coerceIn(0, h - 1)
                String.format("#%06X", 0xFFFFFF and bitmap.getPixel(x, y))
            }
        }.getOrDefault(emptyList())
    }
}
