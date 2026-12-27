package com.eevdf.capabilities.alarmringer

import com.eevdf.kernel.network.CoreRouter
import com.eevdf.kernel.network.Multicasts
import com.eevdf.kernel.network.Node
import com.eevdf.kernel.network.alarmStoppedFields
import com.eevdf.kernel.network.toFields
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.util.Log
import com.eevdf.kernel.clock.Clock
import com.eevdf.kernel.eventbus.AlarmRingingEvent
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import javax.inject.Inject

/**
 * The alarm worker: holds the ringing alarm's wake lock, announces it (`alarm.changed`, the ALARM_ALERT
 * broadcast, the full-screen fallback) and ends it. It is NOT a foreground service and posts no
 * notification: the "Timer expired" notification is a claim on the foreground-service capability,
 * made over the bus by [AlarmExpiry], which then starts this service.
 *
 * ── Responsibilities ──────────────────────────────────────────────────────────
 *
 *  (The countdown, delay and expired notifications are no longer this service's: they are
 *  claims on the foreground-service capability, sent by [AlarmCommandHandler] and [AlarmExpiry].)
 *  ACTION_TIMER_PAUSE  → end the ringing state, let go of the notification claim, stop self.
 *  ACTION_TIMER_EXPIRE → take the long WakeLock, announce the alarm (sound/vibration hear it on the bus).
 *  ACTION_STOP         → stop sound, release WakeLock, let go of the claim, stop self.
 *
 * ── Non-responsibilities ──────────────────────────────────────────────────────
 *
 *  This class does NOT call AlarmManager directly.  All AlarmManager interaction
 *  is owned exclusively by [AlarmScheduler].
 *
 *  This class does NOT decide whether an alarm is valid.  That check belongs in
 *  [TimerAlarmReceiver] via [AlarmScheduler.onAlarmFired].
 *
 * ── Lifecycle rules ───────────────────────────────────────────────────────────
 *
 *  START_NOT_STICKY: if Android kills the service, it is NOT restarted.
 *  The AlarmManager entry in the system process is unaffected by service death —
 *  it will still fire and deliver to TimerAlarmReceiver, which asks AlarmExpiry to
 *  ring again (a claim on foreground-service, then this service).
 *
 *  onDestroy: releases sound and WakeLock only.  Must NOT cancel the alarm.
 *  Cancelling in onDestroy would silently remove the alarm on process death,
 *  which is exactly the bug that caused random alarm disappearance.
 */
@AndroidEntryPoint
class AlarmForegroundService : Service() {

    @Inject lateinit var net: CoreRouter

    /** Kernel's single source of "now" — injected (kernel rule 1). */
    @Inject lateinit var clock: Clock

    companion object {
        private const val TAG = "SchedulerAlarm"


        const val ACTION_TIMER_EXPIRE = "com.eevdf.scheduler.TIMER_EXPIRE"
        const val ACTION_TIMER_PAUSE  = "com.eevdf.scheduler.TIMER_PAUSE"
        const val ACTION_STOP         = "com.eevdf.scheduler.ALARM_STOP"

        const val EXTRA_TASK_NAME      = "task_name"
        const val EXTRA_TASK_TYPE      = "task_type"

        // ── AOSP-Clock-style alarm lifecycle broadcasts ───────────────────────
        // Sent when a timer expiry alarm starts ringing and when it stops, so any
        // component (overlay activity, the service, external apps / Tasker) can
        // stay in sync regardless of which one is foreground.  These are exported
        // with no permission for maximum interop, mirroring AOSP DeskClock's
        // ALARM_ALERT / ALARM_DONE broadcasts.
        const val ACTION_ALARM_ALERT = "com.eevdf.scheduler.ALARM_ALERT"
        const val ACTION_ALARM_DONE  = "com.eevdf.scheduler.ALARM_DONE"

        // The channels and notification ids now live with the notification content
        // ([AlarmNotificationContent]); the ids are kept here only as the public names
        // other classes already use.
        const val NOTIF_ID_EXPIRE = ScreenSwitch.ID_EXPIRE   // AlarmStopReceiver publishes a cancel for it

        /** True from onCreate to onDestroy. A plain command must never create an instance (it would owe Android a startForeground()). */
        @Volatile var running: Boolean = false
            private set

        /** How long to wait for AlarmActivity to actually appear before falling
         *  back to a manual screen wake. See the fallback comment in
         *  ACTION_TIMER_EXPIRE for why this exists. */
        private const val FULLSCREEN_FALLBACK_DELAY_MS = 2_000L


        // ── Public API — called from ViewModel only ───────────────────────────

        /** The countdown pause. The AlarmManager alarm is cancelled here; the countdown notification is released by the command handler (foreground-service). */
        fun timerPause(context: Context) {
            ScheduleSwitch.cancel(context)
            sendIfRunning(context, ACTION_TIMER_PAUSE)
        }

        fun stopAlarm(context: Context) {
            ScheduleSwitch.stop(context)
            // The next expiry may ring (this is also the path a stop that arrives before the
            // service has started takes).
            AlarmRingHandoff.clear()
            sendIfRunning(context, ACTION_STOP)
        }

        fun cancelScheduledAlarm(context: Context) {
            ScheduleSwitch.cancel(context)
        }

        /**
         * A command for an instance that is already running. Never creates one: a new
         * instance started with startForegroundService() would owe Android a
         * startForeground() and have nothing real to show.
         */
        private fun sendIfRunning(context: Context, action: String) {
            if (!running) return
            try {
                context.startService(Intent(context, AlarmForegroundService::class.java).apply { this.action = action })
            } catch (e: Exception) {
                Log.w(TAG, "Could not deliver $action to the running alarm service", e)
            }
        }
    }

    // ── Service state ─────────────────────────────────────────────────────────

    private var isAlarmRinging = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        running = true
        // Nothing is promoted or posted here: the "Timer expired" notification and keeping the
        // process alive are a claim on the foreground-service capability, made over the bus
        // before this service is started (see AlarmExpiry).
        Log.d(TAG, "onCreate: fresh service instance")
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent == null) {
            // No action to act on — just tear down.
            stopSelf(startId)
            return START_NOT_STICKY
        }

        when (intent.action) {
            ACTION_TIMER_PAUSE -> {
                // Alarm is already cancelled (AlarmScheduler.cancel called in timerPause).
                // Stop ringing state and go. stopSelf(startId), not stopSelf(): a newer command
                // must keep the service alive.
                isAlarmRinging = false
                AlarmRingHandoff.clear()
                releaseExpiredClaim()
                stopSelf(startId)
            }

            ACTION_TIMER_EXPIRE -> {
                // The decision (silent? full-screen screen?) was made by AlarmExpiry, which also
                // asked foreground-service — over the bus — to show the "Timer expired"
                // notification and keep this process alive BEFORE this service was started.
                // Guard: only ring once even if the command is delivered twice.
                val pending = AlarmRingHandoff.take()
                if (pending != null && !isAlarmRinging) {
                    isAlarmRinging = true
                    Log.d(TAG, "EXPIRE fired: taskName=${pending.taskName} isDeviceLocked=${isDeviceLocked()}")
                    // Replaces the short lock taken at expiry with the long one.
                    acquireWakeLock()

                    // alarm.changed (rule 3): `sound` and `vibration` (two fully independent
                    // capabilities, each reachable ONLY via the bus) own the playback. This
                    // service has zero import of either. The visual alarm (the notification,
                    // plus AlarmActivity's full-screen intent) does NOT depend on either being
                    // available.
                    alarmPort().multicast(Multicasts.ALARM_CHANGED, AlarmRingingEvent(pending.taskName, pending.taskType, pending.silent).toFields())

                    // AOSP-parity: broadcast that the alarm started ringing so any listener
                    // (overlay, external apps / Tasker) can react. Sent unrestricted (exported,
                    // no permission) for max interop.
                    if (!pending.silent) sendBroadcast(
                        Intent(ACTION_ALARM_ALERT).apply {
                            putExtra(EXTRA_TASK_NAME, pending.taskName)
                            putExtra(EXTRA_TASK_TYPE, pending.taskType)
                        }
                    )

                    // Bounded fallback — nothing more than this one check. The full-screen intent
                    // is the primary mechanism; the platform can still decline to honor it (OEM
                    // policy, battery/standby state, rapid repeat throttling). If we asked for
                    // full-screen and AlarmActivity genuinely never appeared, a manual
                    // startActivity() is attempted once, best-effort.
                    if (pending.attachFullScreenIntent) {
                        Handler(Looper.getMainLooper()).postDelayed({
                            if (isAlarmRinging && !ScreenSwitch.activityShowing) {
                                Log.d(TAG, "Fallback: the alarm page never appeared, attempting direct launch")
                                try {
                                    startActivity(ScreenSwitch.activityIntent(this, pending.taskName))
                                } catch (e: Exception) {
                                    Log.w(TAG, "Fallback direct launch failed", e)
                                }
                            }
                        }, FULLSCREEN_FALLBACK_DELAY_MS)
                    }
                } else {
                    Log.d(TAG, "EXPIRE ignored: nothing handed over, or already ringing (duplicate delivery?)")
                    // A duplicate must not stop an alarm that is ringing; a stray start with nothing to do just ends.
                    if (!isAlarmRinging) stopSelf(startId)
                }
            }

            ACTION_STOP -> stopEverything(startId)
        }

        return START_NOT_STICKY
    }

    override fun onDestroy() {
        super.onDestroy()
        Log.d(TAG, "onDestroy: service instance torn down")
        // Release resources only.  Must NOT cancel AlarmManager here.
        //
        // onDestroy fires in two cases:
        //   1. Explicit stop (ACTION_STOP, ACTION_TIMER_PAUSE): stopEverything()
        //      already reported alarm.changed (waited for, so sound and
        //      vibration are confirmed stopped) before this runs.
        //   2. OOM kill by Android: alarm MUST remain scheduled so it fires later.
        //      No direct SoundManager/VibrationManager calls belong here any
        //      more, and none are missed — a killed process cannot keep a
        //      MediaPlayer or Vibrator running regardless of whether stop()
        //      was called first, so there was never a real gap to cover here.
        //
        // Calling AlarmScheduler.cancel() here would silently remove the alarm
        // in case 2, which is the root cause of the random alarm disappearance bug.
        running = false
        releaseWakeLock()
    }

    // ── WakeLock ──────────────────────────────────────────────────────────────

    /**
     * Restored to FULL_WAKE_LOCK + ACQUIRE_CAUSES_WAKEUP after switching to
     * PARTIAL_WAKE_LOCK regressed the app: the screen stopped waking at all
     * when a timer expired. That change assumed the full-screen intent
     * reliably launches AlarmActivity (which would wake the screen itself via
     * setTurnScreenOn), but that launch is evidently not happening
     * consistently here — so relying on it alone left the phone with no
     * screen wake whatsoever. Reverting to a known-working baseline while the
     * actual full-screen-intent launch issue is investigated separately.
     */
    private fun acquireWakeLock() = AlarmWakeLock.acquire(this, AlarmWakeLock.RING_TIMEOUT_MS)

    private fun releaseWakeLock() = AlarmWakeLock.release()

    // ── Notification ──────────────────────────────────────────────────────────
    //
    // This service builds, posts and promotes NOTHING. The "Timer expired" notification is a claim
    // on the foreground-service capability, made over the bus by AlarmExpiry before this service
    // starts; this service only lets go of the claim when the alarm ends, which takes the
    // notification down.

    private fun alarmPort() = net.port(Node("alarm-ringer", "ring", "alarm-foreground-service.kt"))

    private fun releaseExpiredClaim() {
        runBlocking {
            ClaimLine(net, "ring", "alarm-foreground-service.kt").stop(ScreenSwitch.EXPIRE_OWNER)
        }
    }

    private fun isDeviceLocked(): Boolean {
        val km = getSystemService(KEYGUARD_SERVICE) as? android.app.KeyguardManager
        val keyguardLocked = km?.isKeyguardLocked == true
        val pm = getSystemService(POWER_SERVICE) as? PowerManager
        val screenOff = pm?.isInteractive == false
        return keyguardLocked || screenOff
    }

    // ── Cleanup ───────────────────────────────────────────────────────────────

    private fun stopEverything(startId: Int) {
        val wasRinging = isAlarmRinging
        Log.d(TAG, "stopEverything: wasRinging=$wasRinging")

        if (wasRinging) {
            // Own lookup of the ringing task's name, same as
            // AlarmStopReceiver's — needed BEFORE releaseExpiredClaim()/
            // stopSelf() below, since stopping clears the persisted
            // AlarmState. Falls back to empty string on the (rare) chance
            // persisted state and this service's own isAlarmRinging flag
            // have drifted — sound/vibration's stop() takes no taskName
            // argument at all, so an empty name here costs nothing.
            val ringingTaskName = ScheduleSwitch.ringingTimer(this)?.taskName.orEmpty()

            // sound/vibration (rule 3): this capability has no import of either. The report is waited for, so both have really stopped
            // before the service goes on; every listener has 5 seconds. AlarmStopReceiver reports the same when the user taps Stop:
            // a harmless repeat, since their stop() may be called twice.
            // This is the main thread. A listener that needs it must only post there and return, or it would wait for itself.
            runBlocking { alarmPort().multicast(Multicasts.ALARM_CHANGED, alarmStoppedFields(ringingTaskName)).await() }
        }

        isAlarmRinging = false
        AlarmRingHandoff.clear()
        releaseWakeLock()
        releaseExpiredClaim()
        // AOSP-parity: broadcast that the alarm finished (stopped/dismissed) so any
        // listener stays in sync.  Only emit if it was actually ringing, to avoid
        // spurious DONE events on pause/start teardown.
        if (wasRinging) {
            sendBroadcast(Intent(ACTION_ALARM_DONE))
        }
        stopSelf(startId)
    }
}
