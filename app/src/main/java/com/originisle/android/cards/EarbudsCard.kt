package com.originisle.android.cards

import android.Manifest
import android.annotation.SuppressLint
import android.app.PendingIntent
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.Icon
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import android.view.View
import android.widget.RemoteViews
import com.originisle.android.R
import com.originisle.android.island.OriginIslandConstants
import com.originisle.android.island.PlaygroundService
import com.originisle.android.service.EarbudsVolumeReceiver
import com.originisle.android.ui.PREFS_NAME

/**
 * Earbuds / headphones connected: their name and battery on the island for a few seconds, like the
 * AirPods pop-up — and once more when they drop to [LOW_LEVEL].
 *
 * Needs "Nearby devices" (BLUETOOTH_CONNECT) to receive the connection broadcasts and read the
 * name; the "Earbuds" switch asks for it. The battery comes from the headset itself (HFP/AVRCP);
 * buds that only report it to their own app just show "Connected".
 *
 * Where the island draws our own layouts ([BigCards]) the big card, on a tap of the pill or by
 * itself as the setting says, is a picture of the headphones, their battery and the media volume
 * with − / + buttons. It stays open until a tap outside it or the phone locks; the pill it folds
 * into goes a few seconds later. Elsewhere it's vivo's base card, as before.
 */
@SuppressLint("MissingPermission") // Every entry point checks [hasPermission] first.
object EarbudsCard {

    /** Fixed cast id, next to [FlashlightCard.ID]. */
    const val ID = 35004

    /** The battery usually lands a moment after the connection; wait this long for it. */
    private const val BATTERY_WAIT_MS = 3000L
    private const val SHOW_MS = 4000L
    /** With a big card to open, the pill stays a little longer. */
    private const val CARD_SHOW_MS = 6000L
    private const val VOLUME_RECHECK_MS = 200L
    /** The system's timeout lands this much after our own, which ends the card more gently. */
    private const val TIMEOUT_SLACK_MS = 1000L
    /** The big card's name on the island ([BigCards]). */
    private const val CARD = "originisle_earbuds"
    private const val LOW_LEVEL = 15
    // vivo's own battery colours, with their 30% tracks.
    private const val GREEN = "#FF29E683"
    private const val GREEN_TRACK = "#4C29E683"
    private const val RED = "#FFE44C55"
    private const val RED_TRACK = "#4CE44C55"
    private const val SECONDARY_TEXT = 0x99FFFFFF.toInt()

    // Hidden in the SDK, but the broadcast and its extra are what Settings itself uses.
    private const val ACTION_BATTERY_LEVEL_CHANGED = "android.bluetooth.device.action.BATTERY_LEVEL_CHANGED"
    private const val EXTRA_BATTERY_LEVEL = "android.bluetooth.device.extra.BATTERY_LEVEL"
    // Hidden too; what the volume panel listens to.
    private const val ACTION_VOLUME_CHANGED = "android.media.VOLUME_CHANGED_ACTION"
    private const val EXTRA_VOLUME_STREAM_TYPE = "android.media.EXTRA_VOLUME_STREAM_TYPE"
    private const val DEMO_ADDRESS = "demo"

    private const val TAG = "EarbudsCard"

    private val handler = Handler(Looper.getMainLooper())
    private var app: Context? = null

    private val levels = mutableMapOf<String, Int>()
    /** Devices that connected and are waiting for their battery before the card goes up. */
    private val pending = mutableMapOf<String, Runnable>()
    /** Low battery is announced once per connection. */
    private val warnedLow = mutableSetOf<String>()
    private var showingAddress: String? = null
    private var hideTask: Runnable? = null

    /** What the card shows, to draw it again when the volume moves. */
    private data class Shown(val name: String, val overEar: Boolean, val level: Int, val low: Boolean)
    private var shown: Shown? = null
    private var shownVolume = -1
    /** The big card was open and folded (tap outside, locked): the pill goes soon. */
    private var folded = false

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            runCatching { handle(intent) }.onFailure { Log.e(TAG, "earbuds card failed", it) }
        }
    }

    fun hasPermission(context: Context) =
        context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

    private fun enabled(context: Context): Boolean {
        val prefs = context.getSharedPreferences(PREFS_NAME, 0)
        return prefs.getBoolean("cast_notifications", false) && prefs.getBoolean("cast_earbuds", false) &&
            hasPermission(context)
    }

    /** Called when the listener connects, and again when the switch or permission changes. */
    fun start(context: Context) {
        val ctx = context.applicationContext
        if (app != null || !enabled(ctx)) return
        app = ctx
        val filter = IntentFilter().apply {
            addAction(BluetoothDevice.ACTION_ACL_CONNECTED)
            addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED)
            addAction(ACTION_BATTERY_LEVEL_CHANGED)
            addAction(ACTION_VOLUME_CHANGED)
        }
        // EXPORTED: these come from the Bluetooth app (its own uid), not the system, so a
        // not-exported receiver never gets them. They're protected broadcasts: no app can fake them.
        runCatching { ctx.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED) }
    }

    fun stop() {
        val ctx = app ?: return
        runCatching { ctx.unregisterReceiver(receiver) }
        pending.values.forEach(handler::removeCallbacks)
        pending.clear()
        if (showingAddress != null) hide(ctx)
        app = null
    }

    /** The switch changed: start or stop to match. */
    fun onSettingsChanged(context: Context, listenerConnected: Boolean) {
        if (enabled(context.applicationContext) && listenerConnected) start(context) else stop()
    }

    private fun handle(intent: Intent) {
        val context = app ?: return
        if (intent.action == ACTION_VOLUME_CHANGED) {
            if (intent.getIntExtra(EXTRA_VOLUME_STREAM_TYPE, -1) == AudioManager.STREAM_MUSIC) volumeMoved(context, tapped = false)
            return
        }
        val device = intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java) ?: return
        if (!isAudio(device)) return
        val address = device.address
        when (intent.action) {
            BluetoothDevice.ACTION_ACL_CONNECTED -> {
                warnedLow -= address
                pending.remove(address)?.let(handler::removeCallbacks)
                // Show as soon as the battery arrives, or after the wait without it.
                val task = Runnable {
                    pending.remove(address)
                    show(context, device, levels[address] ?: batteryOf(device), low = false)
                }
                pending[address] = task
                handler.postDelayed(task, BATTERY_WAIT_MS)
            }
            BluetoothDevice.ACTION_ACL_DISCONNECTED -> {
                pending.remove(address)?.let(handler::removeCallbacks)
                levels -= address
                warnedLow -= address
                if (showingAddress == address) hide(context)
            }
            ACTION_BATTERY_LEVEL_CHANGED -> {
                val level = intent.getIntExtra(EXTRA_BATTERY_LEVEL, -1)
                if (level !in 0..100) return
                val before = levels.put(address, level)
                when {
                    pending.containsKey(address) -> {
                        pending.remove(address)?.let(handler::removeCallbacks)
                        show(context, device, level, low = false)
                    }
                    showingAddress == address -> show(context, device, level, low = level <= LOW_LEVEL)
                    level <= LOW_LEVEL && before != null && before > LOW_LEVEL && address !in warnedLow -> {
                        warnedLow += address
                        show(context, device, level, low = true)
                    }
                }
            }
        }
    }

    private fun isAudio(device: BluetoothDevice): Boolean =
        runCatching { device.bluetoothClass?.majorDeviceClass == BluetoothClass.Device.Major.AUDIO_VIDEO }
            .getOrDefault(false)

    /**
     * Over-ear headphones (AirPods Max, Sony WH-…) get the headset icon, everything else buds. The
     * class says "headphones" for some; others report a generic headset, so the name decides then.
     */
    private fun isOverEar(device: BluetoothDevice, name: String): Boolean {
        val cls = runCatching { device.bluetoothClass?.deviceClass }.getOrNull()
        if (cls == BluetoothClass.Device.AUDIO_VIDEO_HEADPHONES) return true
        val n = name.lowercase()
        return OVER_EAR_NAMES.any { it in n }
    }

    // Only names no earbuds share ("Studio Buds", "QuietComfort Earbuds" exist).
    private val OVER_EAR_NAMES = listOf("airpods max", "headphone", "casque", "wh-1000")

    /** BluetoothDevice.getBatteryLevel() is hidden; -1 when it isn't reachable or unknown. */
    private fun batteryOf(device: BluetoothDevice): Int = runCatching {
        BluetoothDevice::class.java.getMethod("getBatteryLevel").invoke(device) as Int
    }.getOrDefault(-1).takeIf { it in 0..100 } ?: -1

    private fun show(context: Context, device: BluetoothDevice, level: Int, low: Boolean) {
        if (!enabled(context)) return
        val name = runCatching { device.alias ?: device.name }.getOrNull()?.takeIf { it.isNotBlank() } ?: "Headphones"
        showingAddress = device.address
        post(context, name, isOverEar(device, name), level, low, arriving = true)
    }

    /** The in-app sample: AirPods Max at 72%, as if they had just connected. */
    fun demo(context: Context) {
        showingAddress = DEMO_ADDRESS
        post(context.applicationContext, "AirPods Max", overEar = true, level = 72, low = false, arriving = true)
    }

    /** − / + on the big card: move the media volume one step, then draw the card again. */
    fun changeVolume(context: Context, up: Boolean) {
        val audio = context.getSystemService(AudioManager::class.java) ?: return
        audio.adjustStreamVolume(
            AudioManager.STREAM_MUSIC,
            if (up) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER,
            0, // no system volume panel: the card is the panel
        )
        val app = context.applicationContext
        volumeMoved(app, tapped = true)
        // Headphones may take the new volume a beat later than the speaker: look once more.
        handler.postDelayed({ volumeMoved(app, tapped = false) }, VOLUME_RECHECK_MS)
    }

    /** The media volume may have moved: redraw the big card. */
    private fun volumeMoved(context: Context, tapped: Boolean) {
        val s = shown ?: return
        if (!BigCards.enabled(context)) return
        if (volume(context).first != shownVolume) {
            post(context, s.name, s.overEar, s.level, s.low)
        } else if (tapped && !BigCards.isOpen(context, CARD)) {
            hideIn(context, CARD_SHOW_MS)
        }
    }

    /** Media volume and its maximum. */
    private fun volume(context: Context): Pair<Int, Int> {
        val audio = context.getSystemService(AudioManager::class.java) ?: return -1 to 0
        return audio.getStreamVolume(AudioManager.STREAM_MUSIC) to audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
    }

    /** Put the card up ([arriving]: connected, battery low), or draw it again. */
    private fun post(
        context: Context, name: String, overEar: Boolean, level: Int, low: Boolean, arriving: Boolean = false,
    ) {
        val known = level in 0..100
        val isLow = known && level <= LOW_LEVEL
        val glyph = if (overEar) R.drawable.ic_headphones else R.drawable.ic_earbuds
        val icon = Icon.createWithResource(context, glyph)
        val click = PendingIntent.getActivity(
            context, ID, Intent(Settings.ACTION_BLUETOOTH_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val big = BigCards.enabled(context)
        if (arriving) {
            folded = false
            BigCards.sync(context)
        }
        val watched = big && BigCards.watch(context, CARD, ID, ::islandChanged)
        val isOpen = big && BigCards.isOpen(context, CARD)
        val open = isOpen || (big && arriving && BigCards.popsOpen(context))
        // Ours runs while the app is awake: the pill waits a moment for a tap, an open card stays.
        // The system's covers the rest, frozen or not.
        val hideMs = when {
            !big || folded -> SHOW_MS
            isOpen -> BigCards.OPEN_BACKSTOP_MS
            else -> CARD_SHOW_MS
        }
        val systemMs = if (open && watched) BigCards.OPEN_BACKSTOP_MS else hideMs
        val intent = Intent(context, PlaygroundService::class.java).apply {
            action = PlaygroundService.ACTION_START
            putExtra("id", ID)
            // Live: our own timer takes it down, not "Hide after".
            putExtra("is_ongoing", true)
            putExtra("oi_scene", "NAVIGATION")
            putExtra("oi_template", OriginIslandConstants.TEMPLATE_BASE) // 4
            // Laid out like OriginOS's own AirPods card (com.android.bluetooth VivoBatteryHelper):
            // "Connected" over the device name, a battery ring with "N%" beside them; on the pill
            // the headphones alone left of the camera and the ring right of it.
            putExtra("title", if (low) "Battery low" else "Connected")
            putExtra("text", name)
            putExtra("oi_left_content", "")
            putExtra("oi_left_icon", icon)
            putExtra("oi_large_icon", icon)
            putExtra("icon_res", glyph)
            if (known) {
                putExtra("oi_right_template", OriginIslandConstants.TEMPLATE_RIGHT_ISLAND_PROGRESS) // 2
                putExtra("oi_progress", level)
                putExtra("oi_card_ring", level)
                putExtra("oi_fg_color", if (isLow) RED else GREEN)
                putExtra("oi_bg_color", if (isLow) RED_TRACK else GREEN_TRACK)
            } else {
                putExtra("oi_right_template", OriginIslandConstants.TEMPLATE_RIGHT_ISLAND_TEXT_ICON) // 4
                putExtra("oi_show_right_icon", false)
                putExtra("oi_right_content", "Connected")
                putExtra("status_chip_text", "Connected")
            }
            if (low) putExtra("oi_light_color", RED)
            putExtra("click_resp", click)
            putExtra("oi_timeout_ms", systemMs + TIMEOUT_SLACK_MS)
            if (big) BigCards.dress(context, this, CARD, bigCard(context, name, overEar, level, low, click), open, watched)
        }
        context.startService(intent)
        shown = Shown(name, overEar, level, low)
        hideIn(context, hideMs)
    }

    private fun bigCard(
        context: Context, name: String, overEar: Boolean, level: Int, low: Boolean, click: PendingIntent,
    ): RemoteViews = RemoteViews(context.packageName, R.layout.island_card_headphones).apply {
        val known = level in 0..100
        val isLow = known && level <= LOW_LEVEL
        setImageViewResource(R.id.hp_art, if (overEar) R.drawable.art_headphones else R.drawable.art_earbuds)
        setTextViewText(R.id.hp_status, if (low) "Battery low" else "Connected")
        setTextColor(R.id.hp_status, if (low) Color.parseColor(RED) else SECONDARY_TEXT)
        setTextViewText(R.id.hp_name, name)
        setViewVisibility(R.id.hp_battery_row, if (known) View.VISIBLE else View.GONE)
        if (known) {
            setViewVisibility(R.id.hp_battery, if (isLow) View.GONE else View.VISIBLE)
            setViewVisibility(R.id.hp_battery_low, if (isLow) View.VISIBLE else View.GONE)
            setProgressBar(if (isLow) R.id.hp_battery_low else R.id.hp_battery, 100, level, false)
            setTextViewText(R.id.hp_level, "$level%")
        }
        val (vol, max) = volume(context)
        shownVolume = vol
        setProgressBar(R.id.hp_volume, max.coerceAtLeast(1), vol.coerceAtLeast(0), false)
        setOnClickPendingIntent(R.id.hp_volume_down, volumeTap(context, up = false))
        setOnClickPendingIntent(R.id.hp_volume_up, volumeTap(context, up = true))
        setOnClickPendingIntent(R.id.hp_root, click)
    }

    private fun volumeTap(context: Context, up: Boolean): PendingIntent = PendingIntent.getBroadcast(
        context, if (up) ID + 2 else ID + 1,
        Intent(context, EarbudsVolumeReceiver::class.java).putExtra(EarbudsVolumeReceiver.EXTRA_UP, up),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun hideIn(context: Context, ms: Long) {
        hideTask?.let(handler::removeCallbacks)
        hideTask = Runnable { hide(context) }.also { handler.postDelayed(it, ms) }
    }

    /**
     * The big card opened (a tap on the pill, or by itself): draw it again to keep it open through
     * redraws, with the long timeout. Folded (tap outside, phone locked): the pill once more, so the
     * system takes it down in a few seconds even if the app is frozen by then.
     */
    private fun islandChanged(context: Context, open: Boolean) {
        val s = shown ?: return
        folded = !open
        post(context, s.name, s.overEar, s.level, s.low)
    }

    private fun hide(context: Context) {
        hideTask?.let(handler::removeCallbacks)
        hideTask = null
        showingAddress = null
        shown = null
        shownVolume = -1
        folded = false
        BigCards.unwatch(context, CARD)
        context.startService(
            Intent(context, PlaygroundService::class.java)
                .setAction(PlaygroundService.ACTION_CANCEL)
                .putExtra("id", ID)
                .putExtra("oi_scene", "NAVIGATION"),
        )
    }
}
