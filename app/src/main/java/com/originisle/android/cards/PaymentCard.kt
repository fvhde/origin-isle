package com.originisle.android.cards

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.View
import android.widget.RemoteViews
import com.originisle.android.R
import com.originisle.android.island.OriginIslandConstants
import com.originisle.android.island.PlaygroundService

/**
 * Apple-Pay-style payment card for the OriginIsland.
 *
 * A payment notification (Google Wallet, Google Pay, Revolut, PayPal, a bank, …) is re-cast as a
 * short two-phase animation, mirroring how Apple shows a tap-to-pay:
 *
 *  1. **Processing** — the app icon with a loading spinner and a "…" chip.
 *  2. **Done** — a green success tick overlays the icon, the amount shows big, the pill turns into a
 *     green "✓" capsule and the island edge glows green. Auto-dismisses a few seconds later.
 *
 * All of this rides on [com.originisle.android.island.OriginIslandBuilder]/[PlaygroundService]: the
 * tick is `iconStatusType` SUCCESS, the spinner is `generatingStatus`, and the glow is the
 * light-effect colour.
 *
 * Where the island draws our own layouts ([BigCards]) the big card shows the amount large with
 * the merchant and the app. Opened from the pill it stays until a tap outside; opened by itself
 * ("Auto") it goes when the card would have.
 */
object PaymentCard {

    /** Apple-style system green. */
    private const val GREEN = "#FF34C759"
    private const val WHITE = "#FFFFFFFF"

    private const val PROCESS_MS = 850L   // spinner phase
    private const val HOLD_MS = 6000L     // how long "Done" stays before auto-dismiss

    /** Folded after the user had it open: the pill goes this much later. */
    private const val FOLDED_MS = 4000L
    private const val TIMEOUT_SLACK_MS = 1000L

    private val handler = Handler(Looper.getMainLooper())

    private class Pay(
        val appIcon: Icon?, val amount: String, val merchant: String, val appLabel: String,
        val clickResp: PendingIntent?,
    ) {
        var done = false
        /** Opened by itself on arrival ("Auto"): it goes when the card would have, open or not. */
        var popped = false
        /** When the card goes (elapsedRealtime). */
        var hideAt = 0L
        val phase = Any()
        val hide = Any()
    }
    private val pays = HashMap<Int, Pay>()

    /**
     * Show the payment animation for [id].
     *
     * @param amount pre-extracted amount string (e.g. "€12.90"); may be blank.
     * @param merchant merchant / payee, or a short description.
     * @param appLabel the source app's name, shown as "Paid with <app>".
     */
    fun post(
        context: Context,
        id: Int,
        appIcon: Icon?,
        amount: String,
        merchant: String,
        appLabel: String,
        clickResp: PendingIntent?,
    ) {
        val app = context.applicationContext
        pays.remove(id)?.let { handler.removeCallbacksAndMessages(it.phase); handler.removeCallbacksAndMessages(it.hide) }
        val pay = Pay(appIcon, amount, merchant, appLabel, clickResp)
        pays[id] = pay

        // Phase 1 — processing (spinner).
        show(app, id, arriving = true)

        // Phase 2 — done (green tick + glow), a beat later so the transition animates.
        handler.postDelayed({
            pay.done = true
            show(app, id)
        }, pay.phase, PROCESS_MS)
    }

    /** The source notification went: so does the card (it's taken down with it). */
    fun forget(context: Context, id: Int) {
        val pay = pays.remove(id) ?: return
        handler.removeCallbacksAndMessages(pay.phase)
        handler.removeCallbacksAndMessages(pay.hide)
        BigCards.unwatch(context, cardName(id))
    }

    private fun cardName(id: Int) = "originisle_pay_$id"

    /**
     * Post the card as it is now. [opened]: the big card just opened (true) or folded (false),
     * which moves when the card goes.
     */
    private fun show(context: Context, id: Int, arriving: Boolean = false, opened: Boolean? = null) {
        val pay = pays[id] ?: return
        val big = BigCards.enabled(context)
        val name = cardName(id)
        if (arriving) BigCards.sync(context)
        val watched = big && BigCards.watch(context, name, id) { ctx, open -> show(ctx, id, opened = open) }
        val now = SystemClock.elapsedRealtime()
        when {
            arriving -> {
                // Auto-dismiss, the way Apple's pill fades out after a payment.
                pay.hideAt = now + PROCESS_MS + HOLD_MS
                pay.popped = big && BigCards.popsOpen(context)
            }
            // Tapped open: it stays until a tap outside (or the system's backstop).
            opened == true && !pay.popped -> pay.hideAt = now + BigCards.OPEN_BACKSTOP_MS
            opened == false -> {
                pay.popped = false
                pay.hideAt = minOf(pay.hideAt, now + FOLDED_MS)
            }
        }
        val open = big && (pay.popped || BigCards.isOpen(context, name))
        val hideMs = (pay.hideAt - now).coerceAtLeast(0)

        val intent = if (pay.done) {
            intent(
                context, id,
                title = pay.amount.ifBlank { "Paid" },
                content = pay.merchant,
                subtext = "Paid with ${pay.appLabel}",
                appIcon = pay.appIcon,
                clickResp = pay.clickResp,
                generating = 0,
                iconStatus = OriginIslandConstants.ICON_STATUS_SUCCESS, // 0 -> green tick
                rightTemplate = OriginIslandConstants.TEMPLATE_RIGHT_ISLAND_CAPSULE_TEXT, // 6
                chip = "✓",
            )
        } else {
            intent(
                context, id,
                title = "Processing…",
                content = pay.amount.ifBlank { pay.merchant },
                subtext = "Paid with ${pay.appLabel}",
                appIcon = pay.appIcon,
                clickResp = pay.clickResp,
                generating = 1,
                iconStatus = -1,
                rightTemplate = OriginIslandConstants.TEMPLATE_RIGHT_ISLAND_LOADING, // 3
                chip = "",
            )
        }
        // The system takes it down too: vivo may have frozen the app by then.
        intent.putExtra("oi_timeout_ms", hideMs + TIMEOUT_SLACK_MS)
        if (big) BigCards.dress(context, intent, name, bigCard(context, pay), open, watched)
        context.startService(intent)

        handler.removeCallbacksAndMessages(pay.hide)
        handler.postDelayed({ dismiss(context, id) }, pay.hide, hideMs)
    }

    private fun dismiss(context: Context, id: Int) {
        forget(context, id)
        context.startService(
            Intent(context, PlaygroundService::class.java)
                .setAction(PlaygroundService.ACTION_CANCEL)
                .putExtra("id", id)
                .putExtra("oi_scene", "NAVIGATION"),
        )
    }

    private fun bigCard(context: Context, pay: Pay) =
        RemoteViews(context.packageName, R.layout.island_card_payment).apply {
            pay.appIcon?.let { setImageViewIcon(R.id.pay_app, it) }
            setTextViewText(R.id.pay_from, pay.appLabel)
            setTextViewText(R.id.pay_state, if (pay.done) "Paid" else "Processing…")
            setTextColor(R.id.pay_state, android.graphics.Color.parseColor(if (pay.done) GREEN else "#99FFFFFF"))
            setViewVisibility(R.id.pay_tick, if (pay.done) View.VISIBLE else View.GONE)
            setViewVisibility(R.id.pay_spin, if (pay.done) View.GONE else View.VISIBLE)
            setTextViewText(R.id.pay_amount, pay.amount.ifBlank { pay.merchant })
            setTextViewText(R.id.pay_merchant, if (pay.amount.isBlank()) "" else pay.merchant)
            setViewVisibility(R.id.pay_merchant, if (pay.amount.isBlank()) View.GONE else View.VISIBLE)
            pay.clickResp?.let { setOnClickPendingIntent(R.id.pay_root, it) }
        }

    private fun intent(
        context: Context,
        id: Int,
        title: String,
        content: String,
        subtext: String,
        appIcon: Icon?,
        clickResp: PendingIntent?,
        generating: Int,
        iconStatus: Int,
        rightTemplate: Int,
        chip: String,
    ): Intent {
        return Intent(context, PlaygroundService::class.java).apply {
            action = PlaygroundService.ACTION_START
            putExtra("id", id)
            putExtra("oi_scene", "NAVIGATION") // granted carrier scene
            putExtra("oi_template", OriginIslandConstants.TEMPLATE_BASE) // 4
            putExtra("oi_right_template", rightTemplate)
            putExtra("title", title)
            putExtra("text", content)
            putExtra("subtext", subtext)
            putExtra("oi_left_content", title)
            putExtra("oi_right_content", chip)
            putExtra("status_chip_text", chip)
            // Use the PAYMENT app's own icon for the card image AND the pill's left icon. Without
            // oi_left_icon the pill falls back to icon_res (our launcher), which looked wrong.
            appIcon?.let {
                putExtra("oi_large_icon", it)
                putExtra("oi_left_icon", it)
            }
            // Small notification/status icon + fallback when there's no app icon: a card glyph, not us.
            putExtra("icon_res", R.drawable.ic_payment)
            putExtra("oi_generating_status", generating)
            putExtra("oi_icon_status_type", iconStatus)
            // Green success accent: chip fill, chip text and the island edge glow.
            putExtra("oi_bg_color", GREEN)
            putExtra("oi_fg_color", if (chip == "✓") WHITE else GREEN)
            putExtra("oi_light_color", GREEN)
            putExtra("oi_force_show", true)
            putExtra("oi_dismiss_when_kill", true)
            clickResp?.let { putExtra("click_resp", it) }
        }
    }
}
