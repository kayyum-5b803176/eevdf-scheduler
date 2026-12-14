package com.eevdf.capabilities.alarmringer

import android.content.Context
import android.util.Log
import com.eevdf.capabilities.settingsstorage.contract.NotificationPrefs
import com.eevdf.kernel.clock.Clock
import com.eevdf.kernel.eventbus.AlarmDelayStartRequest
import com.eevdf.kernel.eventbus.AlarmTimerExpireRequest
import com.eevdf.kernel.eventbus.AlarmTimerStartRequest
import com.eevdf.kernel.eventbus.EventBus
import com.eevdf.kernel.eventbus.ForegroundServiceRequest
import com.eevdf.kernel.eventbus.ForegroundServiceType
import com.eevdf.kernel.eventbus.NotificationContent
import com.eevdf.kernel.eventbus.RestoreReason
import com.eevdf.kernel.eventbus.RestoreRequest
import com.eevdf.kernel.eventbus.Topics
import com.eevdf.kernel.network.Address
import com.eevdf.kernel.network.CoreRouter
import com.eevdf.kernel.network.EndpointHandler
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Subscribes to the 6 alarm command topics.
 *
 * The countdown / delay notification is NOT posted here or in the service any
 * more: it is a claim on the shared `foreground-service` capability, sent over
 * the bus with plain-data content ([AlarmNotificationContent]). Starting a
 * timer sends the claim, pausing releases it, and a second start (or a delay
 * turning into a countdown) re-sends it, which updates the notification in
 * place. Every step is visible in the event log as `foreground-service.*`.
 *
 * AlarmManager scheduling stays with [AlarmScheduler]; the expiry (ring decision, the expired
 * notification as a claim) is [AlarmExpiry], and [AlarmForegroundService] is the worker that rings.
 */
class AlarmCommandHandler(
    private val context: Context,
    private val bus: EventBus,
    private val net: CoreRouter,
    private val clock: Clock,
) {
    /** The timer and expired claims on `foreground-service`, over the network (7.38.0). */
    private val claims = ClaimLine(net, "alarm-command-handler.kt")

    init {
        // Answers task-wake's "is an excluded app in front?": the same detector and Exclude App list an expired timer uses.
        // Any failure (no usage access, a failed read) is "no" — the banner then shows, as it does for the timer.
        net.serve(EXCLUDED_APP_IN_FRONT, "alarm-command-handler.kt", EndpointHandler<Unit, Boolean> { _ ->
            val pkg = try {
                ForegroundAppDetector.getForegroundPackage(context)
            } catch (e: Exception) {
                Log.w(TAG, "getForegroundPackage failed, treating as no match", e)
                null
            }
            NotificationPrefs.isAppExcluded(context, pkg)
        })
        net.serve(SCHEDULE_START, "alarm-command-handler.kt", EndpointHandler<AlarmTimerStartRequest, Unit> { req ->
            cancelMissedNotice()
            AlarmScheduler.schedule(context, req.taskName, req.alarmSecs, req.taskType)
            claimTimerNotification(AlarmNotificationContent.timer(req.taskName, req.remainingSecs, clock.nowEpochMillis()))
        })
        net.serve(SCHEDULE_PAUSE, "alarm-command-handler.kt", EndpointHandler<Unit, Unit> { _ ->
            AlarmForegroundService.timerPause(context)
            releaseTimerNotification()
        })
        net.serve(RING_EXPIRE, "alarm-command-handler.kt", EndpointHandler<AlarmTimerExpireRequest, Unit> { req ->
            // Release the countdown first, in the same main-thread step as the expired alarm's
            // claim below, so the expired notification becomes the foreground service's own at
            // once instead of first appearing as a second, plain notification and being updated.
            releaseTimerNotification()
            // The in-app expiry — also the recovery that finishes a run which ran out while the app was closed — ends this
            // timer. A saved "Scheduled" left behind would be restored or announced as missed again at the next restore.
            val saved = AlarmScheduler.currentState(context)
            if (saved is AlarmState.Scheduled && saved.taskName == req.taskName) AlarmScheduler.cancel(context)
            cancelMissedNotice()
            AlarmExpiry.requestRing(context, bus, net, clock, req.taskName, req.taskType)
        })
        net.serve(RING_STOP, "alarm-command-handler.kt", EndpointHandler<Unit, Unit> { _ ->
            cancelMissedNotice()
            AlarmForegroundService.stopAlarm(context)
            // Also when the worker service is not running (stopped before it started): the
            // notification is a claim, so let go of it here too. Safe if it is not held.
            claims.stop(AlarmNotificationContent.EXPIRE_OWNER)
        })
        net.serve(SCHEDULE_CANCEL, "alarm-command-handler.kt", EndpointHandler<Unit, Unit> { _ ->
            AlarmForegroundService.cancelScheduledAlarm(context)
        })
        net.serve(SCHEDULE_DELAY_START, "alarm-command-handler.kt", EndpointHandler<AlarmDelayStartRequest, Unit> { req ->
            claimTimerNotification(AlarmNotificationContent.delay(req.taskName, req.delaySecs, clock.nowEpochMillis()))
        })
        // boot-receiver: the system may have forgotten the timer alarm (a boot after the first unlock, an app update, a
        // force-stop). The saved AlarmState is rebuilt into AlarmManager. Idempotent; kept inside the bus's 5 s limit.
        bus.subscribe(Topics.SYSTEM_RESTORE_REQUESTED, CAPABILITY_ID) { req -> onRestore(req) }
        bus.subscribe(Topics.FOREGROUND_SERVICE_REFUSED, CAPABILITY_ID) { owner ->
            when (owner) {
                // Android refused to keep the countdown alive in the background. The timer and its
                // AlarmManager alarm are unaffected; only the ongoing notification is missing.
                AlarmNotificationContent.TIMER_OWNER ->
                    Log.w(TAG, "Countdown notification refused by Android (foreground-service.refused)")
                // The expired alarm could not be shown or its worker started. Do not leave the
                // "already ringing" guard set or the wake lock held; a later expiry must still ring.
                AlarmNotificationContent.EXPIRE_OWNER -> {
                    Log.e(TAG, "Expired alarm refused by Android (foreground-service.refused)")
                    AlarmRingHandoff.clear()
                    AlarmWakeLock.release()
                }
            }
        }
    }

    private suspend fun claimTimerNotification(content: NotificationContent) {
        claims.start(
            ForegroundServiceRequest(
                ownerId = AlarmNotificationContent.TIMER_OWNER,
                type = ForegroundServiceType.SPECIAL_USE,
                content = content,
            ),
        )
    }

    /**
     * What the saved timer alarm needs after a restore ([TimerRestorePlan] decides; [AlarmState] is the source of truth):
     *
     *  • Still in the future: back into AlarmManager with the same trigger time; the countdown notification is posted again
     *    when something was actually lost (a boot or update, or the alarm was gone from AlarmManager).
     *  • Due, but not more than 2 minutes ago: rings as a normal expiry (the same path the alarm broadcast takes).
     *  • More than 2 minutes late: a silent "Missed timer" notice, and nothing else. The state stays, so opening the app
     *    finishes the run exactly as it does for a timer that ran out while the app was closed, and rings once.
     *
     * With the app on screen a late timer is left to the screen, which finishes it itself.
     */
    private suspend fun onRestore(req: RestoreRequest) {
        val state = AlarmState.read(context, req.nowEpochMs)
        val appOnScreen = bus.getLast(Topics.APP_FOREGROUND_CHANGED) == true
        val line = when (TimerRestorePlan.decide(state, req)) {
            TimerRestorePlan.Action.NONE -> "no timer to restore"
            TimerRestorePlan.Action.REARM -> {
                state as AlarmState.Scheduled
                val lost = !AlarmScheduler.isArmedInSystem(context)
                AlarmScheduler.rearm(context, state)
                if (lost || req.reason != RestoreReason.PROCESS_START) {
                    val remainingSecs = ((state.triggerEpoch - req.nowEpochMs) / 1000L).coerceAtLeast(1L)
                    claimTimerNotification(AlarmNotificationContent.timer(state.taskName, remainingSecs, req.nowEpochMs))
                }
                "timer re-armed, due ${AlarmNotificationContent.formatDue(state.triggerEpoch)}"
            }
            TimerRestorePlan.Action.RING_LATE -> {
                state as AlarmState.Scheduled
                if (appOnScreen) {
                    "timer due ${AlarmNotificationContent.formatDue(state.triggerEpoch)}: app open, left to the screen"
                } else {
                    // The same steps as the alarm broadcast: Scheduled → Ringing (once), then ask for the ring.
                    if (AlarmScheduler.onAlarmFired(context)) {
                        val ringing = AlarmScheduler.currentState(context) as? AlarmState.Ringing
                        if (ringing != null) {
                            withTimeoutOrNull(RING_BUDGET_MS) {
                                AlarmExpiry.requestRing(context, bus, net, clock, ringing.taskName, ringing.taskType)
                            }
                        }
                    }
                    "timer was due ${AlarmNotificationContent.formatDue(state.triggerEpoch)}: rung as a late alarm"
                }
            }
            TimerRestorePlan.Action.MISSED -> {
                state as AlarmState.Scheduled
                if (!appOnScreen) {
                    bus.publish(
                        Topics.NOTIFICATION_POST_REQUESTED,
                        AlarmNotificationContent.missed(state.taskName, state.triggerEpoch),
                        CAPABILITY_ID,
                    )
                }
                "timer missed (was due ${AlarmNotificationContent.formatDue(state.triggerEpoch)}): silent notice, waits for the app"
            }
        }
        bus.publish(Topics.SYSTEM_RESTORE_REPORTED, "alarm-ringer (${req.reason}): $line", CAPABILITY_ID)
    }

    private suspend fun cancelMissedNotice() {
        bus.publish(Topics.NOTIFICATION_CANCEL_REQUESTED, AlarmNotificationContent.ID_MISSED, CAPABILITY_ID)
    }

    private suspend fun releaseTimerNotification() {
        claims.stop(AlarmNotificationContent.TIMER_OWNER)
    }

    private companion object {
        const val CAPABILITY_ID = "alarm-ringer"
        const val TAG = "SchedulerAlarm"

        // The alarm commands, served on the packet network (7.36.0). Senders: task-list-screen (the timer owner) and multi-device-sync.
        val SCHEDULE_START = Address("alarm-ringer", "schedule-start")
        val SCHEDULE_PAUSE = Address("alarm-ringer", "schedule-pause")
        val SCHEDULE_CANCEL = Address("alarm-ringer", "schedule-cancel")
        val SCHEDULE_DELAY_START = Address("alarm-ringer", "schedule-delay-start")
        val RING_EXPIRE = Address("alarm-ringer", "ring-expire")
        val RING_STOP = Address("alarm-ringer", "ring-stop")
        val EXCLUDED_APP_IN_FRONT = Address("alarm-ringer", "excluded-app-in-front")
        /** The late ring of a restore, kept inside the bus's 5 s limit. */
        const val RING_BUDGET_MS = 4_000L
    }
}
