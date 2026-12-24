package com.originisle.android.cards

import android.app.Notification
import android.content.Context
import android.graphics.drawable.Drawable
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.ProgressBar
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

    /** The layout's progress bar, its colour, and the large picture beside the texts, if any. */
    data class Track(val progress: Int, val max: Int, val color: Int?, val picture: Drawable?)

    /** The bar the layout shows (Bolt's trip has one per colour, all but one hidden), or null. */
    fun track(context: Context, n: Notification): Track? {
        val shown = mutableListOf<View>().also { list -> inflate(context, n)?.let { visible(it, list) } }
        val bar = shown.filterIsInstance<ProgressBar>().firstOrNull { !it.isIndeterminate && it.max > 0 }
            ?: return null
        val picture = shown.filterIsInstance<ImageView>()
            .firstOrNull { idName(it).replace("_", "").contains("largeicon", ignoreCase = true) }?.drawable
        return Track(bar.progress, bar.max, bar.progressTintList?.defaultColor, picture)
    }

    /** The layout's visible texts in layout order: the collapsed one, else the expanded one. */
    fun read(context: Context, n: Notification): List<Line> {
        val shown = mutableListOf<View>().also { list -> inflate(context, n)?.let { visible(it, list) } }
        return shown.filterIsInstance<TextView>().mapNotNull { v ->
            v.text?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let { Line(idName(v), it) }
        }
    }

    private fun inflate(context: Context, n: Notification): View? {
        @Suppress("DEPRECATION")
        val views = n.contentView ?: n.bigContentView ?: return null
        return runCatching { views.apply(context, FrameLayout(context)) }.getOrNull()
    }

    /** Every view showing, in layout order. */
    private fun visible(v: View, out: MutableList<View>) {
        if (v.visibility != View.VISIBLE) return
        out += v
        if (v is ViewGroup) for (i in 0 until v.childCount) visible(v.getChildAt(i), out)
    }

    private fun idName(v: View): String =
        if (v.id == View.NO_ID) "" else runCatching { v.resources.getResourceEntryName(v.id) }.getOrDefault("")
}
