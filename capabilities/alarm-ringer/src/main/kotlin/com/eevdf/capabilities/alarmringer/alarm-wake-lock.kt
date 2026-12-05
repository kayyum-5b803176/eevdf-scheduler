package com.eevdf.capabilities.alarmringer

import android.content.Context
import android.os.PowerManager

/**
 * The alarm's screen-on wake lock, held by the process rather than by one Service instance.
 *
 * The expiry now crosses a short hop before the alarm service runs (decision → claim on
 * `foreground-service` → service start). The lock is taken at the very first moment — in the
 * AlarmManager receiver or the bus handler — with a short timeout, and the service replaces it
 * with the long one when it takes over. If the hop ever fails, the short lock times out by itself.
 */
internal object AlarmWakeLock {

    private const val TAG = "EEVDFScheduler:AlarmWake"

    /** The service's hold: as long as an alarm can sensibly ring. */
    const val RING_TIMEOUT_MS = 3_600_000L

    private var lock: PowerManager.WakeLock? = null

    /** Takes a new lock, then lets go of the previous one, so the device is never uncovered in between. */
    @Synchronized
    fun acquire(context: Context, timeoutMs: Long, screen: Boolean = true) {
        val pm = context.applicationContext.getSystemService(Context.POWER_SERVICE) as PowerManager
        // [screen] false (a user that is not in the foreground, with "foreground user" on): the CPU stays awake for the work
        // underneath, the screen does not light.
        @Suppress("DEPRECATION")
        val flags = if (screen) {
            PowerManager.FULL_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP or PowerManager.ON_AFTER_RELEASE
        } else {
            PowerManager.PARTIAL_WAKE_LOCK
        }
        val fresh = pm.newWakeLock(flags, TAG).also { it.acquire(timeoutMs) }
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
