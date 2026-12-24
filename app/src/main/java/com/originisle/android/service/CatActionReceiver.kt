package com.originisle.android.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.originisle.android.cards.CatCard
import com.originisle.android.cat.CatAction

/** Feed, Play and Pet on the cat's big island card. */
class CatActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val name = intent.getStringExtra(EXTRA_ACTION)
        CatCard.onAction(context, CatAction.entries.firstOrNull { it.name == name } ?: return)
    }

    companion object {
        const val EXTRA_ACTION = "action"
    }
}
