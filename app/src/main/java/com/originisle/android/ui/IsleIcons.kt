package com.originisle.android.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/**
 * The redesign's line icons, from the same 24×24 SVG paths as the design mockups. Drawn in black;
 * `Icon`'s tint recolors them.
 */
object IsleIcons {
    val Bell = stroke("bell", "M6 8a6 6 0 0 1 12 0c0 7 3 9 3 9H3s3-2 3-9", "M10.3 21a1.94 1.94 0 0 0 3.4 0")
    val Music = stroke("music", "M9 18V5l12-2v13", circle(6f, 18f, 3f), circle(18f, 16f, 3f))
    val Clock = stroke("clock", circle(12f, 12f, 9f), "M12 7v5l3 2")
    val Moon = stroke("moon", "M12 3a6 6 0 0 0 9 9 9 9 0 1 1-9-9Z")
    val Lock = stroke("lock", roundRect(5f, 11f, 14f, 10f, 2f), "M8 11V7a4 4 0 0 1 8 0v4")
    val Grid = stroke(
        "grid",
        roundRect(4f, 4f, 6.5f, 6.5f, 1.6f), roundRect(13.5f, 4f, 6.5f, 6.5f, 1.6f),
        roundRect(4f, 13.5f, 6.5f, 6.5f, 1.6f), roundRect(13.5f, 13.5f, 6.5f, 6.5f, 1.6f),
    )
    val Pulse = stroke("pulse", "M22 12h-4l-3 9L9 3l-3 9H2")
    val ChevronRight = stroke("chevron-right", "m9 18 6-6-6-6", width = 2f)
    val Back = stroke("back", "m15 18-6-6 6-6", width = 2.2f)
    val Send = stroke("send", "M22 2 11 13", "M22 2 15 22l-4-9-9-4 20-7z")
    val Refresh = stroke(
        "refresh",
        "M3 12a9 9 0 0 1 15-6.7L21 8", "M21 3v5h-5", "M21 12a9 9 0 0 1-15 6.7L3 16", "M3 21v-5h5",
    )
    val Trash = stroke("trash", "M3 6h18", "M8 6V4h8v2", "M6 6l1 14h10l1-14")
    val Search = stroke("search", circle(11f, 11f, 7f), "m21 21-4.3-4.3")
    val Close = stroke("close", "M18 6 6 18", "m6 6 12 12")
    val Check = stroke("check", "M20 6 9 17l-5-5", width = 2.6f)
    val Dash = stroke("dash", "M6 12h12", width = 2.6f)
    val Shield = stroke("shield", "M12 3l8 3v6c0 5-3.5 8-8 9-4.5-1-8-4-8-9V6z")
    val Battery = stroke("battery", roundRect(2f, 7f, 17f, 10f, 2f), "M22 11v2", "M6 10v4")
    val Heart = stroke("heart", "M19 14c1.5-1.5 3-3.2 3-5.5A5.5 5.5 0 0 0 16.5 3c-1.8 0-3 .5-4.5 2-1.5-1.5-2.7-2-4.5-2A5.5 5.5 0 0 0 2 8.5c0 2.3 1.5 4 3 5.5l7 7Z")
    val Power = stroke("power", "M12 2v10", "M18.4 6.6a9 9 0 1 1-12.8 0")
    val Download = stroke("download", "M12 3v12", "m7 10 5 5 5-5", "M5 21h14")
    val Key = stroke("key", circle(7.5f, 15.5f, 5.5f), "m21 2-9.6 9.6", "m15.5 7.5 3 3L22 7l-3-3")
    val Bolt = stroke("bolt", "M13 2 3 14h9l-1 8 10-12h-9l1-8z")
    val Trophy = stroke(
        "trophy", "M7 4h10v5a5 5 0 0 1-10 0z", "M7 6H4.5a2.5 2.5 0 0 0 3 3.9", "M17 6h2.5a2.5 2.5 0 0 1-3 3.9",
        "M12 14v4", "M8 21h8", "M9 18h6",
    )
    val Headphones = stroke(
        "headphones", "M3 18v-6a9 9 0 0 1 18 0v6",
        "M21 19a2 2 0 0 1-2 2h-1a2 2 0 0 1-2-2v-3a2 2 0 0 1 2-2h3z",
        "M3 19a2 2 0 0 0 2 2h1a2 2 0 0 0 2-2v-3a2 2 0 0 0-2-2H3z",
    )
    val Buttons = stroke("buttons", roundRect(2f, 8f, 9f, 8f, 2.5f), roundRect(13f, 8f, 9f, 8f, 2.5f))
    /** The island's pill above the big card it opens into. */
    val BigCard = stroke("big-card", roundRect(8f, 2f, 8f, 4f, 2f), roundRect(3f, 9f, 18f, 13f, 4f))
    val Camera = stroke(
        "camera", "M14.5 4h-5L7 7H4a2 2 0 0 0-2 2v9a2 2 0 0 0 2 2h16a2 2 0 0 0 2-2V9a2 2 0 0 0-2-2h-3z",
        circle(12f, 13f, 3f),
    )
    val Flashlight = stroke(
        "flashlight", "M18 6c0 2-2 2-2 4v10a2 2 0 0 1-2 2h-4a2 2 0 0 1-2-2V10c0-2-2-2-2-4V2h12z",
        "M6 6h12", "M12 12v.01",
    )

    val Cat = stroke(
        "cat", "M12 20c-4.4 0-8-2.9-8-7.3V4l4.2 3.3h7.6L20 4v8.7c0 4.4-3.6 7.3-8 7.3Z",
        "M9 12.5v.5", "M15 12.5v.5",
    )

    val More = filled("more", circle(5f, 12f, 2f), circle(12f, 12f, 2f), circle(19f, 12f, 2f))
    val Stop = filled("stop", roundRect(5f, 5f, 14f, 14f, 3f))
}

private fun circle(cx: Float, cy: Float, r: Float) =
    "M${cx - r} ${cy}a$r $r 0 1 0 ${2 * r} 0a$r $r 0 1 0 ${-2 * r} 0Z"

private fun roundRect(x: Float, y: Float, w: Float, h: Float, r: Float) =
    "M${x + r} ${y}h${w - 2 * r}a$r $r 0 0 1 $r ${r}v${h - 2 * r}a$r $r 0 0 1 ${-r} ${r}" +
        "h${-(w - 2 * r)}a$r $r 0 0 1 ${-r} ${-r}v${-(h - 2 * r)}a$r $r 0 0 1 $r ${-r}Z"

private fun stroke(name: String, vararg paths: String, width: Float = 2f): ImageVector =
    ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
        paths.forEach {
            addPath(
                pathData = addPathNodes(it),
                stroke = SolidColor(Color.Black),
                strokeLineWidth = width,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            )
        }
    }.build()

private fun filled(name: String, vararg paths: String): ImageVector =
    ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
        paths.forEach { addPath(pathData = addPathNodes(it), fill = SolidColor(Color.Black)) }
    }.build()
