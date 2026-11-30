package com.originisle.android.island

import android.os.Build

/**
 * Which OriginOS this is, and what its island can draw.
 *
 * The version is vivo's `ro.vivo.os.version` (15.0 on OriginOS 5, 16 on 6, 17 on 7), else the
 * same number at the start of the build id (`PD2445_A_15.0.22.0.W10`). 0 when neither says.
 */
object OriginOs {

    val version: Int by lazy { parse(systemProperty("ro.vivo.os.version"), Build.DISPLAY) }

    /**
     * The row-of-buttons card (template 8) is OriginOS 6 and up. OriginOS 5 drops a card that uses
     * it without a word, not even the rewrite PlaygroundService.onRejected waits for (#12, #15),
     * so there a card with buttons goes up as the base card, its first button as the capsule.
     */
    val hasButtonRow: Boolean get() = hasButtonRow(version)

    internal fun hasButtonRow(version: Int) = version == 0 || version >= 16

    internal fun parse(prop: String?, display: String?): Int {
        prop?.trim()?.substringBefore('.')?.toIntOrNull()?.let { return it }
        return display?.let { BUILD_ID.find(it) }?.groupValues?.get(1)?.toIntOrNull() ?: 0
    }

    private val BUILD_ID = Regex("""_(\d{2})\.\d+\.\d+""")

    private fun systemProperty(key: String): String? = runCatching {
        Class.forName("android.os.SystemProperties").getMethod("get", String::class.java).invoke(null, key) as String
    }.getOrNull()?.takeIf { it.isNotBlank() }
}
