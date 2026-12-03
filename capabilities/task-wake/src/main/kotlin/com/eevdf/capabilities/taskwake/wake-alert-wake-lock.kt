package com.eevdf.capabilities.taskwake

import android.content.Context
import android.os.PowerManager

/**
 * The screen-on wake lock of a preempt alert that fires while the app is closed — the same job the timer's
 * expiry lock does for an expired alarm, held by the process rather than by a service. It is taken when the
 * alert starts, released when the card is answered, and times out by itself if the answer never comes.
 */
internal object WakeAlertWakeLock {

    private const val TAG = "EEVDFScheduler:WakeAlert"

    /** Longest an unanswered alert keeps the screen awake. */
    const val TIMEOUT_MS = 10L * 60 * 1000

    private var lock: PowerManager.WakeLock? = null

    @Synchronized
    fun acquire(context: Context) {
        val pm = context.applicationContext.getSystemService(Context.POWER_SERVICE) as PowerManager
        @Suppress("DEPRECATION")
        val fresh = pm.newWakeLock(
            PowerManager.FULL_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP or PowerManager.ON_AFTER_RELEASE,
            TAG,
        ).also { it.acquire(TIMEOUT_MS) }
        val old = lock
        lock = fresh
        old?.let { if (it.isHeld) it.release() }
    }

    @Synchronized
    fun release() {
        lock?.let { if (it.isHeld) it.release() }
        lock = null
    }
}
