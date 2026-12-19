package com.originisle.android.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.originisle.android.cards.EarbudsCard

/** − / + on the headphones' big island card. */
class EarbudsVolumeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        EarbudsCard.changeVolume(context, intent.getBooleanExtra(EXTRA_UP, true))
    }

    companion object {
        const val EXTRA_UP = "up"
    }
}
