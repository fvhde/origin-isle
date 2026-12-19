package com.originisle.android.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.originisle.android.cards.BigCards

/** A tap on the pill of one of our big cards: open it ([BigCards.onPillTap]). */
class BigCardReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val card = intent.getStringExtra(EXTRA_CARD) ?: return
        BigCards.onPillTap(context.applicationContext, card)
    }

    companion object {
        const val EXTRA_CARD = "card"
    }
}
