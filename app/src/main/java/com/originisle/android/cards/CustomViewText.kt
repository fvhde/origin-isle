package com.originisle.android.cards

import android.app.Notification
import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView

/**
 * What an app's own notification layout says. Some apps leave the notification's title and text
 * empty and draw everything in a layout of their own (Citymapper's trip: "Ride 4 stops to",
 * "Bretagne", "(4 stops away)"). This inflates that layout here, as the shade does, and reads its
 * text views. Main thread: a layout may hold views that need a Looper.
 */
object CustomViewText {

    /** One text on the layout: its view's id name ("notification_title") and what it shows. */
    data class Line(val id: String, val text: String)

    /** The layout's visible texts in layout order: the collapsed one, else the expanded one. */
    fun read(context: Context, n: Notification): List<Line> {
        @Suppress("DEPRECATION")
        val views = n.contentView ?: n.bigContentView ?: return emptyList()
        val root = runCatching { views.apply(context, FrameLayout(context)) }.getOrNull() ?: return emptyList()
        return mutableListOf<Line>().also { collect(root, it) }
    }

    private fun collect(v: View, out: MutableList<Line>) {
        if (v.visibility != View.VISIBLE) return
        when (v) {
            is TextView -> v.text?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let { out += Line(idName(v), it) }
            is ViewGroup -> for (i in 0 until v.childCount) collect(v.getChildAt(i), out)
        }
    }

    private fun idName(v: View): String =
        if (v.id == View.NO_ID) "" else runCatching { v.resources.getResourceEntryName(v.id) }.getOrDefault("")
}
