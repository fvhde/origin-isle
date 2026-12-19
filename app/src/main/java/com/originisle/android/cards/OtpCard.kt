package com.originisle.android.cards

import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.service.notification.StatusBarNotification
import android.widget.RemoteViews
import com.originisle.android.R
import com.originisle.android.island.OriginIslandConstants
import com.originisle.android.island.PlaygroundService
import com.originisle.android.service.CopyCodeReceiver
import com.originisle.android.service.IconCache

/**
 * Login / verification code card: the code big on the card and in the pill, and tapping either
 * (or the "Copy" capsule) copies it — see [CopyCodeReceiver], which also takes the card down.
 *
 * Where the island draws our own layouts ([BigCards]) the big card is the code in large digits
 * with a Copy button, under the app it came from. Opened, it stays until a tap outside; folded,
 * the pill goes a few seconds later.
 *
 * Shown even in "Live only" mode, where the plain message carrying it would otherwise be filtered
 * out; it's the one kind of message you're always waiting on.
 */
object OtpCard {

    /** Codes go stale fast; don't leave one sitting on the island. */
    private const val HOLD_MS = 120_000L
    /** Folded after the user had it open: the pill goes this much later. */
    private const val FOLDED_MS = 4000L
    private const val TIMEOUT_SLACK_MS = 1000L

    private val handler = Handler(Looper.getMainLooper())

    private class Code(val code: String, val appLabel: String, val pkg: String) {
        /** When the code is stale and the card goes whatever happens (elapsedRealtime). */
        var expiresAt = 0L
        /** When the card goes. */
        var hideAt = 0L
        /** Opened by itself on arrival ("Auto"). */
        var popped = false
        val hide = Any()
    }

    /** The codes up, by card id, to draw a card again when its big card opens. */
    private val codes = HashMap<Int, Code>()

    fun post(context: Context, sbn: StatusBarNotification, code: String, appLabel: String) {
        val app = context.applicationContext
        val id = IconCache.castIdFor(sbn)
        codes.remove(id)?.let { handler.removeCallbacksAndMessages(it.hide) }
        codes[id] = Code(code, appLabel, sbn.packageName)
        show(app, id, arriving = true)
    }

    /** The in-app sample: a six-digit code from Origin Isle itself. */
    fun demo(context: Context) {
        val app = context.applicationContext
        codes.remove(DEMO_ID)?.let { handler.removeCallbacksAndMessages(it.hide) }
        codes[DEMO_ID] = Code("482913", "Origin Isle", app.packageName)
        show(app, DEMO_ID, arriving = true)
    }

    private const val DEMO_ID = 40090

    private fun cardName(id: Int) = "originisle_code_$id"

    /**
     * Post the card as it is now. [opened]: its big card just opened (true) or folded (false),
     * which moves when the card goes.
     */
    private fun show(app: Context, id: Int, arriving: Boolean = false, opened: Boolean? = null) {
        val c = codes[id] ?: return
        val appIcon = runCatching {
            Icon.createWithResource(c.pkg, app.packageManager.getApplicationInfo(c.pkg, 0).icon)
        }.getOrNull()

        val copy = PendingIntent.getBroadcast(
            app, id,
            Intent(app, CopyCodeReceiver::class.java)
                .putExtra(CopyCodeReceiver.EXTRA_CODE, c.code)
                .putExtra("cast_id", id),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val copyAction = Notification.Action.Builder(
            Icon.createWithResource(app, R.drawable.ic_key), "Copy", copy,
        ).build()

        val big = BigCards.enabled(app)
        val name = cardName(id)
        if (arriving) BigCards.sync(app)
        val watched = big && BigCards.watch(app, name, id) { ctx, open -> show(ctx, id, opened = open) }
        val now = SystemClock.elapsedRealtime()
        when {
            arriving -> {
                c.expiresAt = now + HOLD_MS
                c.popped = big && BigCards.popsOpen(app)
                // Not opened, the user's "Hide after" takes it down sooner, as it always has.
                c.hideAt = if (c.popped) minOf(c.expiresAt, now + BigCards.OPEN_BACKSTOP_MS) else c.expiresAt
            }
            opened == true -> c.hideAt = minOf(c.expiresAt, now + BigCards.OPEN_BACKSTOP_MS)
            opened == false -> {
                c.popped = false
                c.hideAt = minOf(c.hideAt, now + FOLDED_MS)
            }
        }
        val open = big && (c.popped || BigCards.isOpen(app, name))
        val hideMs = (c.hideAt - now).coerceAtLeast(0)

        val intent = Intent(app, PlaygroundService::class.java).apply {
            action = PlaygroundService.ACTION_START
            putExtra("id", id)
            putExtra("oi_scene", "NAVIGATION")
            putExtra("oi_template", OriginIslandConstants.TEMPLATE_BASE) // 4
            putExtra("oi_right_template", OriginIslandConstants.TEMPLATE_RIGHT_ISLAND_CAPSULE_TEXT) // 6
            putExtra("title", spaced(c.code))
            putExtra("text", "Login code · ${c.appLabel}")
            putExtra("source_app", c.appLabel)
            putExtra("source_pkg", c.pkg)
            putExtra("oi_left_content", "")
            putExtra("oi_right_content", c.code)
            putExtra("status_chip_text", c.code)
            putExtra("icon_res", R.drawable.ic_key)
            appIcon?.let {
                putExtra("oi_left_icon", it)
                putExtra("oi_large_icon", it)
            }
            putParcelableArrayListExtra("actions", arrayListOf(copyAction))
            // The whole card copies: that's the one thing anyone tapping a code wants.
            putExtra("source_content_intent", copy)
            putExtra("oi_force_show", true)
            // Ours below may never run: vivo freezes the app soon after. The system's does.
            putExtra("oi_timeout_ms", hideMs + TIMEOUT_SLACK_MS)
            if (big) BigCards.dress(app, this, name, bigCard(app, c, appIcon, copy), open, watched)
        }
        app.startService(intent)
        handler.removeCallbacksAndMessages(c.hide)
        handler.postDelayed({ cancel(app, id) }, c.hide, hideMs)
    }

    private fun bigCard(context: Context, c: Code, appIcon: Icon?, copy: PendingIntent) =
        RemoteViews(context.packageName, R.layout.island_card_code).apply {
            appIcon?.let { setImageViewIcon(R.id.code_app, it) }
            setTextViewText(R.id.code_from, "Login code · ${c.appLabel}")
            setTextViewText(R.id.code_value, spaced(c.code))
            setOnClickPendingIntent(R.id.code_copy, copy)
            setOnClickPendingIntent(R.id.code_root, copy)
        }

    fun cancel(context: Context, id: Int) {
        codes.remove(id)?.let {
            handler.removeCallbacksAndMessages(it.hide)
            BigCards.unwatch(context, cardName(id))
        }
        context.startService(
            Intent(context, PlaygroundService::class.java)
                .setAction(PlaygroundService.ACTION_CANCEL)
                .putExtra("id", id)
                .putExtra("oi_scene", "NAVIGATION"),
        )
    }

    /** "482913" -> "482 913", easier to read off the card; 4–5 digit codes stay as they are. */
    private fun spaced(code: String): String =
        if (code.length >= 6) code.chunked((code.length + 1) / 2).joinToString(" ") else code
}
