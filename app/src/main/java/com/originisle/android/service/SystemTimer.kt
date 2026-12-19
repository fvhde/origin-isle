package com.originisle.android.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.service.notification.StatusBarNotification
import com.originisle.android.R

/**
 * A timer the system keeps. vivo freezes a background app within seconds, and its `Handler` timers
 * stop with it; a card that has to change later (a goal's few seconds on the pill ending) would
 * stay as it is until something wakes the app. So such a change also posts a quiet notification
 * that the system takes down when the time comes ([Notification.Builder.setTimeoutAfter]): its
 * removal reaches our notification listener, which wakes the app, and [onRemoved] runs the task.
 *
 * Whichever comes first, the app's own timer or this one, the task runs once: the card's own timer
 * should [cancel] this one.
 */
object SystemTimer {

    const val TAG = "originisle_timer"
    private const val CHANNEL = "originisle_timers"
    private const val EXTRA_SEQ = "originisle.timer.seq"

    private class Task(val seq: Int, val run: () -> Unit)
    private val tasks = HashMap<Int, Task>()
    private var seq = 0

    /** Run [task] in [delayMs], frozen app or not. One timer per [id]: a new one replaces it. */
    fun schedule(context: Context, id: Int, delayMs: Long, task: () -> Unit) {
        val app = context.applicationContext
        val nm = app.getSystemService(NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL, "Island timers", NotificationManager.IMPORTANCE_MIN).apply {
                    description = "A few seconds at a time, so the island changes on time"
                    setShowBadge(false)
                    setSound(null, null)
                    enableVibration(false)
                    lockscreenVisibility = Notification.VISIBILITY_SECRET
                },
            )
        }
        val mine = ++seq
        tasks[id] = Task(mine, task)
        val n = Notification.Builder(app, CHANNEL)
            .setSmallIcon(R.drawable.ic_timer)
            .setContentTitle("Updating the island")
            .setTimeoutAfter(delayMs.coerceAtLeast(1))
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setLocalOnly(true)
            .setVisibility(Notification.VISIBILITY_SECRET)
            .build()
        n.extras.putInt(EXTRA_SEQ, mine)
        runCatching { nm.notify(TAG, id, n) }.onFailure { tasks.remove(id) }
    }

    /** The app's own timer got there first. */
    fun cancel(context: Context, id: Int) {
        if (tasks.remove(id) == null) return
        runCatching { context.getSystemService(NotificationManager::class.java)?.cancel(TAG, id) }
    }

    /** From the listener: one of our timer notifications went. If it's still the live one, its time came. */
    fun onRemoved(sbn: StatusBarNotification) {
        val task = tasks[sbn.id] ?: return
        if (sbn.notification.extras.getInt(EXTRA_SEQ, -1) != task.seq) return
        tasks.remove(sbn.id)
        task.run()
    }
}
