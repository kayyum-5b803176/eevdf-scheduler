package com.eevdf.capabilities.alarmringer

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.util.Log
import androidx.core.app.ServiceCompat
import com.eevdf.capabilities.notification.NotificationContentBuilder
import com.eevdf.capabilities.permissions.PermissionChecker
import com.eevdf.capabilities.settingsstorage.state.NotificationPrefs
import com.eevdf.kernel.clock.Clock
import com.eevdf.kernel.eventbus.AlarmRingingEvent
import com.eevdf.kernel.eventbus.EventBus
import com.eevdf.kernel.eventbus.Topics
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.runBlocking
import javax.inject.Inject

/**
 * Foreground service that owns the notification UI and alarm sound/wake.
 *
 * ── Responsibilities ──────────────────────────────────────────────────────────
 *
 *  (The countdown and delay notifications are no longer this service's: they are
 *  claims on the foreground-service capability, sent by [AlarmCommandHandler].)
 *  ACTION_TIMER_PAUSE  → remove notification, stop self.
 *  ACTION_TIMER_EXPIRE → acquire WakeLock, play alarm sound, show expired UI.
 *  ACTION_STOP         → stop sound, release WakeLock, stop self.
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
 *  it will still fire and deliver to TimerAlarmReceiver, which will restart the
 *  service via startForegroundService.
 *
 *  onDestroy: releases sound and WakeLock only.  Must NOT cancel the alarm.
 *  Cancelling in onDestroy would silently remove the alarm on process death,
 *  which is exactly the bug that caused random alarm disappearance.
 */
@AndroidEntryPoint
class AlarmForegroundService : Service() {

    @Inject lateinit var bus: EventBus

    /** Kernel's single source of "now" — injected the same way [bus] is (kernel rule 1). */
    @Inject lateinit var clock: Clock

    /**
     * Started at [onCreate] because [Service] callbacks (`onStartCommand`,
     * `onDestroy`) are not `suspend`, but [EventBus.publish] is. Cancelled in
     * [onDestroy] — the service is short-lived per ring, so this scope's
     * lifetime matches it exactly; nothing here needs to outlive the service.
     */
    private lateinit var scope: CoroutineScope

    companion object {
        private const val TAG = "SchedulerAlarm"

        /** How long to wait for the multi-device ring decision before ringing anyway. */
        private const val SHOULD_RING_TIMEOUT_MS = 1_000L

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
        const val NOTIF_ID_EXPIRE = AlarmNotificationContent.ID_EXPIRE   // AlarmStopReceiver publishes a cancel for it

        /** True from onCreate to onDestroy. A plain command must never create an instance (it would owe Android a startForeground()). */
        @Volatile var running: Boolean = false
            private set

        /** How long to wait for AlarmActivity to actually appear before falling
         *  back to a manual screen wake. See the fallback comment in
         *  ACTION_TIMER_EXPIRE for why this exists. */
        private const val FULLSCREEN_FALLBACK_DELAY_MS = 2_000L

        private const val WAKE_TAG     = "EEVDFScheduler:AlarmWake"
        private const val WAKE_TIMEOUT = 3_600_000L   // 1 hour max

        // ── Public API — called from ViewModel only ───────────────────────────

        /**
         * Call when the timer starts.
         * Schedules the Doze-immune alarm via AlarmScheduler (not inline here),
         * then starts the foreground service to show the countdown notification.
         *
         * @param remainingSecs  Seconds shown in the countdown notification (current execute slice).
         * @param alarmSecs      Seconds until the AlarmManager fires.  For NOTIFICATION tasks this
         *                       equals the sum of all remaining (execute + wait) cycles so the alarm
         *                       is set ONCE for the full cycle duration rather than being cancelled
         *                       and re-set on every execute→wait→execute transition.
         *                       Defaults to [remainingSecs] for all non-NOTIFICATION tasks.
         */
        /** The countdown pause. The AlarmManager alarm is cancelled here; the countdown notification is released by the command handler (foreground-service). */
        fun timerPause(context: Context) {
            AlarmScheduler.cancel(context)
            sendIfRunning(context, ACTION_TIMER_PAUSE)
        }

        fun timerExpire(context: Context, taskName: String, taskType: String = "DEFAULT") {
            val intent = Intent(context, AlarmForegroundService::class.java).apply {
                action = ACTION_TIMER_EXPIRE
                putExtra(EXTRA_TASK_NAME, taskName)
                putExtra(EXTRA_TASK_TYPE, taskType)
            }
            // Started with startForegroundService, so onStartCommand promotes with the REAL
            // expired notification (there is no placeholder).
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stopAlarm(context: Context) {
            AlarmScheduler.stop(context)
            sendIfRunning(context, ACTION_STOP)
        }

        fun cancelScheduledAlarm(context: Context) {
            AlarmScheduler.cancel(context)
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

    private var wakeLock: PowerManager.WakeLock? = null
    private var isAlarmRinging = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        running = true
        scope = CoroutineScope(Dispatchers.Main.immediate + SupervisorJob())
        // There is deliberately NO startForeground() here and no placeholder notification.
        // The old "Starting…" placeholder was posted here and the real notification was
        // posted separately a moment later by a different route (NotificationManager.notify);
        // when the placeholder reached the system last it replaced the real one and stayed.
        // Now the only command that makes this service foreground is EXPIRE, and it promotes
        // with the real expired notification (see promoteExpired). The countdown and delay
        // notifications are claims on the foreground-service capability, not this service.
        Log.d(TAG, "onCreate: fresh service instance")
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent == null) {
            // No action to act on — just tear down.
            stopForegroundCompat()
            stopSelf(startId)
            return START_NOT_STICKY
        }

        val taskName   = intent.getStringExtra(EXTRA_TASK_NAME) ?: ""
        val taskType   = intent.getStringExtra(EXTRA_TASK_TYPE) ?: "DEFAULT"

        when (intent.action) {
            ACTION_TIMER_PAUSE -> {
                // Alarm is already cancelled (AlarmScheduler.cancel called in timerPause).
                // Just remove the notification and stop. stopSelf(startId), not stopSelf():
                // a newer command (a quick EXPIRE) must keep the service alive.
                stopForegroundCompat()
                stopSelf(startId)
            }

            ACTION_TIMER_EXPIRE -> {
                // Guard: only ring once even if the intent is delivered twice.
                // AlarmScheduler.onAlarmFired() is the primary guard (in receiver),
                // isAlarmRinging is the secondary in-process guard.
                if (!isAlarmRinging) {
                    isAlarmRinging = true
                    Log.d(TAG, "EXPIRE fired: taskName=$taskName isDeviceLocked=${isDeviceLocked()}")
                    acquireWakeLock()

                    // app.foreground-changed (rule 3): app-foreground is a
                    // genuinely generic capability now (no per-Activity
                    // exceptions — see its manifest.kt) — reached via the bus
                    // retained value, never a direct import. AlarmActivity
                    // itself would otherwise flip that flag true while the
                    // alarm overlay is showing and could suppress the very
                    // notification whose full-screen intent launched it, or a
                    // second alarm racing shortly after the first is
                    // dismissed — see AlarmOverlayTracker's KDoc for the full
                    // history of that bug. The fix stays local to this
                    // capability: AND the bus value with our own overlay
                    // signal, rather than the generic tracker learning our
                    // screen names.
                    //
                    // Foreground-app detection is a best-effort UsageStatsManager
                    // read for the Exclude App feature only. Isolated in its own
                    // try/catch: if it throws on some OEM/edge case, that must
                    // degrade to "no match" — it must never take down the alarm
                    // itself, which is a far worse failure than one missed
                    // Exclude App check.
                    val appForeground = (bus.getLast(Topics.APP_FOREGROUND_CHANGED) ?: false) &&
                        !AlarmOverlayTracker.isShowing
                    val foregroundPkg = if (appForeground) null else try {
                        ForegroundAppDetector.getForegroundPackage(this)
                    } catch (e: Exception) {
                        Log.w(TAG, "getForegroundPackage failed, treating as no match", e)
                        null
                    }
                    val excludeAppMatch = !appForeground &&
                        NotificationPrefs.isAppExcluded(this, foregroundPkg)

                    // Multi-device sync (rule 3: asked over the bus, never
                    // imported): in Handover mode only the phone used last
                    // rings; this one then shows the alarm WITHOUT sound,
                    // vibration, banner or full-screen screen, and stops when
                    // the ringing phone is stopped. No answer within a second
                    // (sync not set up, or slow) means ring as always.
                    val silent = try {
                        runBlocking {
                            withTimeoutOrNull(SHOULD_RING_TIMEOUT_MS) {
                                bus.request(Topics.ALARM_SHOULD_RING_REQUESTED, taskName, "alarm-ringer")
                            }
                        } == false
                    } catch (e: Exception) {
                        false
                    }
                    val policy = AlarmNotificationPolicy.decide(
                        appForeground = appForeground,
                        excludeAppMatch = excludeAppMatch,
                        lockScreenOverlayEnabled = NotificationPrefs.isLockScreenOverlayEnabled(this),
                    )
                    val decision = if (silent) policy.copy(suppressBanner = true, attachFullScreenIntent = false) else policy
                    AlarmDeliveryLog.recordRinging(this, taskName, clock.nowEpochMillis())

                    Log.d(
                        TAG,
                        "EXPIRE decision: appForeground=$appForeground foregroundPkg=$foregroundPkg " +
                            "excludeAppMatch=$excludeAppMatch suppressBanner=${decision.suppressBanner} " +
                            "attachFullScreenIntent=${decision.attachFullScreenIntent} " +
                            "canUseFullScreenIntent=${PermissionChecker.canUseFullScreenIntent(this)}"
                    )

                    promoteExpired(taskName, decision.suppressBanner, decision.attachFullScreenIntent)

                    // alarm.ringing (rule 3): `sound` and `vibration` (two
                    // fully independent capabilities, each reachable ONLY via
                    // the bus) own this playback now — this used to be a
                    // direct SoundManager.startAlarmForType()/VibrationManager.
                    // startAlarmForType() call right here. This service has
                    // zero import of either capability. The visual alarm
                    // (this notification, plus AlarmActivity's full-screen
                    // intent below) does NOT depend on either being available
                    // — only the sound/vibration layers do, matching their
                    // own fallbackWhenUnavailable KDocs ("never load-bearing
                    // for alarm delivery").
                    scope.launch { bus.publish(Topics.ALARM_RINGING, AlarmRingingEvent(taskName, taskType, silent), "alarm-ringer") }

                    // AOSP-parity: broadcast that the alarm started ringing so any
                    // listener (overlay, external apps / Tasker) can react.  Sent
                    // unrestricted (exported, no permission) for max interop.
                    if (!silent) sendBroadcast(
                        Intent(ACTION_ALARM_ALERT).apply {
                            putExtra(EXTRA_TASK_NAME, taskName)
                            putExtra(EXTRA_TASK_TYPE, taskType)
                        }
                    )

                    // Bounded fallback — nothing more than this one check. The
                    // full-screen intent is the primary, correct mechanism (see
                    // promoteExpired); the platform can still decline
                    // to honor it for reasons outside app control (OEM policy,
                    // battery/standby state, rapid repeat throttling — all
                    // observed in practice). If we asked for full-screen and
                    // AlarmActivity genuinely never appeared, a manual
                    // startActivity() is attempted once, best-effort: it may
                    // itself be blocked by background-start restrictions, but
                    // costs nothing to try, since acquireWakeLock() has already
                    // woken the screen either way.
                    if (decision.attachFullScreenIntent) {
                        Handler(Looper.getMainLooper()).postDelayed({
                            if (isAlarmRinging && !AlarmActivity.isShowing) {
                                Log.d(TAG, "Fallback: AlarmActivity never appeared, attempting direct launch")
                                try {
                                    startActivity(AlarmActivity.createIntent(this, taskName))
                                } catch (e: Exception) {
                                    Log.w(TAG, "Fallback direct launch failed", e)
                                }
                            }
                        }, FULLSCREEN_FALLBACK_DELAY_MS)
                    }
                } else {
                    Log.d(TAG, "EXPIRE ignored: isAlarmRinging guard already true (duplicate delivery?)")
                    // A second startForegroundService() call still expects a startForeground():
                    // repeat the one already built (same id, same content — nothing changes).
                    expiredNotification?.let { promote(it) }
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
        //      already published Topics.ALARM_STOPPED (blocking, so sound and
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
        scope.cancel()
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
    private fun acquireWakeLock() {
        releaseWakeLock()
        val pm = getSystemService(POWER_SERVICE) as PowerManager
        @Suppress("DEPRECATION")
        wakeLock = pm.newWakeLock(
            PowerManager.FULL_WAKE_LOCK          or
            PowerManager.ACQUIRE_CAUSES_WAKEUP   or
            PowerManager.ON_AFTER_RELEASE,
            WAKE_TAG
        ).also { it.acquire(WAKE_TIMEOUT) }
    }

    private fun releaseWakeLock() {
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
    }

    // ── Notifications ─────────────────────────────────────────────────────────
    //
    // This service builds and posts NOTHING itself. The expired notification is described
    // as plain data ([AlarmNotificationContent.expired]), built by the notification
    // capability's builder, and handed to the one startForeground() call that Android
    // requires this service to make for the alarm.

    private var expiredNotification: android.app.Notification? = null

    private fun promoteExpired(taskName: String, suppressBanner: Boolean, attachFullScreenIntent: Boolean) {
        val content = AlarmNotificationContent.expired(taskName, clock.nowEpochMillis(), suppressBanner, attachFullScreenIntent)
        val notification = NotificationContentBuilder.build(this, content)
        Log.d(TAG, "Posting notification: hasFullScreenIntent=${notification.fullScreenIntent != null} isSilent=$suppressBanner")
        expiredNotification = notification
        promote(notification)
    }

    private fun promote(notification: android.app.Notification) {
        ServiceCompat.startForeground(
            this, NOTIF_ID_EXPIRE, notification,
            // The manifest declares specialUse; only API 34+ knows that type constant.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            else ServiceInfo.FOREGROUND_SERVICE_TYPE_MANIFEST,
        )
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
            // AlarmStopReceiver's — needed BEFORE stopForegroundCompat()/
            // stopSelf() below, since stopping clears the persisted
            // AlarmState. Falls back to empty string on the (rare) chance
            // persisted state and this service's own isAlarmRinging flag
            // have drifted — sound/vibration's stop() takes no taskName
            // argument at all, so an empty name here costs nothing.
            val ringingTaskName = (AlarmScheduler.currentState(this) as? AlarmState.Ringing)?.taskName.orEmpty()

            // sound/vibration (rule 3): a BLOCKING publish, not a direct call —
            // this capability has zero import of `sound`/`vibration` at all.
            // Reliability comes from runIsolated's bounded 5s timeout inside
            // EventBus.publish, not from calling SoundManager/VibrationManager
            // directly: publish() (structured concurrency) does not return
            // until every subscriber's handler has completed or been cut off,
            // so blocking on it here gives the exact same "confirmed stopped
            // before we proceed" guarantee the old direct calls gave, entirely
            // through the bus. AlarmStopReceiver ALSO publishes this same
            // topic independently (with its own taskName lookup) when the
            // user taps Stop — a harmless duplicate, since sound/vibration's
            // own stop() is idempotent; this call is what makes the guarantee
            // unconditional rather than dependent on that receiver's async,
            // fire-and-forget publish happening to land in time.
            runBlocking { bus.publish(Topics.ALARM_STOPPED, ringingTaskName, "alarm-ringer") }
        }

        isAlarmRinging = false
        releaseWakeLock()
        stopForegroundCompat()
        // AOSP-parity: broadcast that the alarm finished (stopped/dismissed) so any
        // listener stays in sync.  Only emit if it was actually ringing, to avoid
        // spurious DONE events on pause/start teardown.
        if (wasRinging) {
            sendBroadcast(Intent(ACTION_ALARM_DONE))
        }
        stopSelf(startId)
    }

    private fun stopForegroundCompat() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } else {
            @Suppress("DEPRECATION")
            stopForeground(true)
        }
        // Belt and braces, over the bus like every other cancel: the expired notification
        // (the countdown one belongs to the foreground-service capability now).
        runBlocking { bus.publish(Topics.NOTIFICATION_CANCEL_REQUESTED, NOTIF_ID_EXPIRE, "alarm-ringer") }
    }
}
