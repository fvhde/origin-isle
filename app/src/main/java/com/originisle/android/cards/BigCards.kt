package com.originisle.android.cards

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.widget.RemoteViews
import com.originisle.android.island.OriginIslandConstants
import com.originisle.android.island.OriginOs
import com.originisle.android.service.BigCardReceiver
import com.originisle.android.service.SystemTimer
import com.originisle.android.ui.PREFS_NAME
import org.json.JSONObject

/**
 * Our own big cards: since SystemUIPlugin 17.0.9.51 the island draws a layout of ours as the card
 * (template 7, [OriginOs.hasCustomCard]). What every such card shares lives here: the "Big cards"
 * setting, the extras that make a post one, and which of them the user has open.
 *
 * A card stays the pill until tapped, unless the setting says to open it when it arrives. Open, it
 * stays open until a tap outside it or the phone locks. Older islands, the setting on "Off", or an
 * island that refused one of ours: cards post exactly what they did before, vivo's templates.
 *
 * vivo freezes a background app within seconds, foreground service or not, and what the island
 * reports meanwhile is lost to it: observers, jobs and alarms all wait for a thaw. So the pill's
 * tap comes to us (a tap thaws the app) and we open the card ourselves; and while one is open, a
 * timer the system keeps ([SystemTimer]) wakes the app every few seconds to look at the island,
 * so a fold is seen even then. Failing all that, the system's timeout ([OPEN_BACKSTOP_MS]).
 */
object BigCards {

    const val KEY_MODE = "cast_big_cards"
    /** The pill; the big card on a tap. */
    const val MODE_TAP = "tap"
    /** The big card opens by itself when the card arrives (connected, plugged in, a code…). */
    const val MODE_OPEN = "open"
    /** vivo's cards, as before. */
    const val MODE_OFF = "off"

    /**
     * A card that ends by itself goes this long after its last post or tap, even open: the app may
     * be frozen when it folds, and the system's timeout is what's sure to take the pill down.
     */
    const val OPEN_BACKSTOP_MS = 60_000L

    // What the island writes about itself (IslandNotifyHelper in SystemUIPlugin).
    private const val ISLAND_STATE = "current_island_state"
    private const val ISLAND_STATE_JSON = "island_state_json"
    /** current_island_state while a big card is open. */
    private const val ISLAND_CARD_OPEN = 4
    /** island_state_json "state" when a card has just opened (ISLAND_CARD_EXPAND). */
    private const val EVENT_CARD_EXPAND = 2
    /** After a tap opens a card, the island takes a moment to say so; until then it's open. */
    private const val OPENING_MS = 1_500L
    /** While one of ours is open, the island is looked at this often, frozen app or not. */
    private const val CHECK_MS = 5_000L
    /** [SystemTimer]'s id for that look. */
    private const val CHECK_TIMER = 49_990

    private val handler = Handler(Looper.getMainLooper())
    private var observer: ContentObserver? = null
    private val listeners = HashMap<String, (Context, Boolean) -> Unit>()
    /** Each watched card's island id, to forget it when its notification goes. */
    private val ids = HashMap<String, Int>()
    /** Which of our cards is open, by its name; null for none. */
    private var openName: String? = null
    private var openedAt = 0L
    private val flips = HashMap<String, Boolean>()
    private var checking = false

    @Volatile
    private var refused = false

    fun mode(context: Context): String =
        context.getSharedPreferences(PREFS_NAME, 0).getString(KEY_MODE, MODE_TAP) ?: MODE_TAP

    /** This island draws our layouts (the setting is only offered then). */
    fun available(context: Context) = OriginOs.hasCustomCard(context)

    /** Post our own big card rather than vivo's. */
    fun enabled(context: Context) = !refused && available(context) && mode(context) != MODE_OFF

    /** Open the big card by itself when the card arrives. */
    fun popsOpen(context: Context) = mode(context) == MODE_OPEN

    /** The island turned one of ours down: vivo's cards for all of them until the app restarts. */
    fun onRefused() {
        refused = true
    }

    /**
     * Whether card [name] is open. Asks the island first when we think it is: a fold missed while
     * the app was frozen mustn't open the card again with the next post (a clock, a poll).
     */
    fun isOpen(context: Context, name: String): Boolean {
        if (openName == name) onIslandChanged(context.applicationContext)
        return openName == name
    }

    /**
     * Follow the island for card [name]: [onChange] hears it open (true) and fold (false), on the
     * main thread. False when this build keeps the island's state from apps; then an opened card
     * folds after vivo's 5 s, and the card can't hear it.
     */
    fun watch(context: Context, name: String, id: Int, onChange: (Context, Boolean) -> Unit): Boolean {
        val app = context.applicationContext
        if (observer == null) {
            val resolver = app.contentResolver
            val o = object : ContentObserver(handler) {
                override fun onChange(selfChange: Boolean) = onIslandChanged(app)
            }
            val ok = runCatching {
                Settings.Secure.getInt(resolver, ISLAND_STATE, -1) // throws if we may not read it
                resolver.registerContentObserver(Settings.Secure.getUriFor(ISLAND_STATE), false, o)
                resolver.registerContentObserver(Settings.Secure.getUriFor(ISLAND_STATE_JSON), false, o)
            }.isSuccess
            if (!ok) return false
            observer = o
        }
        listeners[name] = onChange
        ids[name] = id
        return true
    }

    /**
     * Our card [id] was taken down (its time ran out, swiped, cancelled): its card hears nothing
     * more, so a fold seen afterwards doesn't put it back. Before [onIslandChanged].
     */
    fun cardGone(context: Context, id: Int) {
        ids.filterValues { it == id }.keys.forEach { unwatch(context, it) }
    }

    /** Card [name] is gone. */
    fun unwatch(context: Context, name: String) {
        listeners.remove(name)
        ids.remove(name)
        flips.remove(name)
        if (openName == name) openName = null
        if (listeners.isEmpty()) {
            observer?.let { runCatching { context.applicationContext.contentResolver.unregisterContentObserver(it) } }
            observer = null
            openName = null
        }
        keepChecking(context)
    }

    /**
     * Make [intent], a PlaygroundService post with its vivo card all set, our big card [name]:
     * [views] as the card, open while [open] (it is, or should open now). What the post already
     * carries stays: it's the pill, and the card PlaygroundService falls back to if the island
     * refuses ours. [watched] is what [watch] returned. [redraw] false: nothing on the card
     * changed, let the island skip it.
     */
    fun dress(
        context: Context, intent: Intent, name: String, views: RemoteViews, open: Boolean, watched: Boolean,
        redraw: Boolean = true,
    ) {
        intent.putExtra("oi_fallback_template", intent.getIntExtra("oi_template", OriginIslandConstants.TEMPLATE_BASE))
        intent.putExtra("oi_template", OriginIslandConstants.TEMPLATE_NOTIF_CUSTOM) // 7
        intent.putExtra("oi_custom_template", views)
        intent.putExtra("oi_callback_infos", name)
        if (watched) {
            // The pill's tap comes to us, and we open the card: the island's own opening may
            // happen while the app is frozen, and the card would end on the pill's short timeout.
            intent.putExtra(
                "oi_pill_click",
                PendingIntent.getBroadcast(
                    context, name.hashCode(),
                    Intent(context, BigCardReceiver::class.java).putExtra(BigCardReceiver.EXTRA_CARD, name),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                ),
            )
        }
        if (open) {
            // Every post while open: a redraw without it folds the card into the pill.
            intent.putExtra("oi_force_show_card", true)
            // Until a tap outside, when we can see it fold; else vivo folds it after 5 s.
            intent.putExtra("oi_card_stays_open", watched)
        }
        // The island redraws a card only when its text changes: every other post, a ZWSP. A card
        // posted often ([redraw] false while nothing shown changed) keeps the last one: no redraw.
        val flip = (flips[name] ?: false) != redraw
        flips[name] = flip
        intent.putExtra("text", intent.getStringExtra("text").orEmpty() + if (flip) "​" else "")
    }

    /**
     * Catch up with the island without telling anyone, before a card arrives: a fold the app
     * missed while frozen mustn't take the new card down.
     */
    fun sync(context: Context) {
        if (observer == null) return
        openName = runCatching { openNow(context) }.getOrDefault(openName)
        keepChecking(context)
    }

    /** The pill of card [name] was tapped: it's open now; the card posts itself open. */
    fun onPillTap(context: Context, name: String) {
        val listener = listeners[name] ?: return
        val before = openName
        openName = name
        openedAt = System.currentTimeMillis()
        keepChecking(context)
        if (before != null && before != name) listeners[before]?.invoke(context, false)
        listener(context, true)
    }

    /**
     * Look at the island again (our observer, or the app just woke up) and tell a card that
     * opened or folded.
     */
    fun onIslandChanged(context: Context) {
        if (observer == null) return
        val now = runCatching { openNow(context) }.getOrDefault(openName)
        if (now == openName) return
        val before = openName
        openName = now
        keepChecking(context)
        before?.let { listeners[it]?.invoke(context, false) }
        now?.let { listeners[it]?.invoke(context, true) }
    }

    /**
     * While one of ours is open, look at the island again every [CHECK_MS], on a timer the system
     * keeps: vivo freezes the app, the observer's calls are lost then, and a fold would go unseen
     * until something else woke it. None open: no timer.
     */
    private fun keepChecking(context: Context) {
        val app = context.applicationContext
        if (openName != null && !checking) {
            checking = true
            SystemTimer.schedule(app, CHECK_TIMER, CHECK_MS) {
                checking = false
                onIslandChanged(app)
                keepChecking(app)
            }
        } else if (openName == null && checking) {
            checking = false
            SystemTimer.cancel(app, CHECK_TIMER)
        }
    }

    /** Which of ours is open now. The JSON is the island's last event, maybe about another card. */
    private fun openNow(context: Context): String? {
        val resolver = context.contentResolver
        if (Settings.Secure.getInt(resolver, ISLAND_STATE, 0) != ISLAND_CARD_OPEN) {
            // Just tapped open: the island hasn't caught up yet.
            return if (System.currentTimeMillis() - openedAt < OPENING_MS) openName else null
        }
        val json = Settings.Secure.getString(resolver, ISLAND_STATE_JSON)?.takeIf { it.isNotBlank() }
            ?.let(::JSONObject) ?: return openName
        val ours = json.optString("sourcePackageName") == context.packageName
        val name = json.optString("callbackInfos").takeIf { ours && it in listeners }
        return when {
            json.optInt("state", -1) == EVENT_CARD_EXPAND -> name // someone else's card: null
            openName != null -> openName // an event about another island while ours stays open
            else -> name
        }
    }
}
