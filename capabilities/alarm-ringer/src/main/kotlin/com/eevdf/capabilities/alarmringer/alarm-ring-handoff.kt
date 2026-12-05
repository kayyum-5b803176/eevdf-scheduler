package com.eevdf.capabilities.alarmringer

/**
 * What [AlarmExpiry] decided, handed to [AlarmForegroundService] in memory. Both run in the same
 * process: the claim that makes the process foreground is made first, then the service is started
 * inside it, so the decision (silent? full-screen screen?) does not need to travel in an Intent.
 *
 * Also the one process-wide "an alarm is ringing" guard that used to be a field of the service:
 * an expiry can arrive twice (the AlarmManager receiver and the app's own timer both fire), and
 * only the first may ring.
 */
internal object AlarmRingHandoff {

    data class Pending(
        val taskName: String,
        val taskType: String,
        /** Another phone rings instead: no sound, no vibration, no banner. */
        val silent: Boolean,
        /** The full-screen alarm screen was asked for; the service checks it really appeared. */
        val attachFullScreenIntent: Boolean,
        /** "Foreground user" is on and this user is not in front: the screen must not light either. */
        val quiet: Boolean = false,
    )

    private val lock = Any()
    private var ringing = false
    private var pending: Pending? = null

    /** True for the first caller until [clear]; false while an alarm is already ringing. */
    fun tryBegin(): Boolean = synchronized(lock) {
        if (ringing) false else { ringing = true; true }
    }

    fun put(value: Pending) = synchronized(lock) { pending = value }

    /** The decision for the service to act on; returned once. */
    fun take(): Pending? = synchronized(lock) { pending.also { pending = null } }

    /** The alarm is over (stopped, paused, or never started): the next expiry may ring. */
    fun clear() = synchronized(lock) { ringing = false; pending = null }
}
