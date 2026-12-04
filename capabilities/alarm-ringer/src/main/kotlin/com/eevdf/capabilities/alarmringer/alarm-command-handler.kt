package com.eevdf.capabilities.alarmringer

import android.content.Context
import android.util.Log
import com.eevdf.capabilities.settingsstorage.state.NotificationPrefs
import com.eevdf.kernel.clock.Clock
import com.eevdf.kernel.eventbus.AlarmDelayStartRequest
import com.eevdf.kernel.eventbus.AlarmTimerExpireRequest
import com.eevdf.kernel.eventbus.AlarmTimerStartRequest
import com.eevdf.kernel.eventbus.EventBus
import com.eevdf.kernel.eventbus.ForegroundServiceRequest
import com.eevdf.kernel.eventbus.ForegroundServiceType
import com.eevdf.kernel.eventbus.NotificationContent
import com.eevdf.kernel.eventbus.Topics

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
    private val clock: Clock,
) {
    init {
        // Answers task-wake's "is an excluded app in front?": the same detector and Exclude App list an expired timer uses.
        // Any failure (no usage access, a failed read) is "no" — the banner then shows, as it does for the timer.
        bus.respondTo(Topics.EXCLUDED_APP_IN_FRONT_REQUESTED, CAPABILITY_ID) { _ ->
            val pkg = try {
                ForegroundAppDetector.getForegroundPackage(context)
            } catch (e: Exception) {
                Log.w(TAG, "getForegroundPackage failed, treating as no match", e)
                null
            }
            NotificationPrefs.isAppExcluded(context, pkg)
        }
        bus.subscribe(Topics.ALARM_TIMER_START_REQUESTED, CAPABILITY_ID) { req: AlarmTimerStartRequest ->
            AlarmScheduler.schedule(context, req.taskName, req.alarmSecs, req.taskType)
            claimTimerNotification(AlarmNotificationContent.timer(req.taskName, req.remainingSecs, clock.nowEpochMillis()))
        }
        bus.subscribe(Topics.ALARM_TIMER_PAUSE_REQUESTED, CAPABILITY_ID) {
            AlarmForegroundService.timerPause(context)
            releaseTimerNotification()
        }
        bus.subscribe(Topics.ALARM_TIMER_EXPIRE_REQUESTED, CAPABILITY_ID) { req: AlarmTimerExpireRequest ->
            // Release the countdown first, in the same main-thread step as the expired alarm's
            // claim below, so the expired notification becomes the foreground service's own at
            // once instead of first appearing as a second, plain notification and being updated.
            releaseTimerNotification()
            AlarmExpiry.requestRing(context, bus, clock, req.taskName, req.taskType)
        }
        bus.subscribe(Topics.ALARM_STOP_REQUESTED, CAPABILITY_ID) {
            AlarmForegroundService.stopAlarm(context)
            // Also when the worker service is not running (stopped before it started): the
            // notification is a claim, so let go of it here too. Safe if it is not held.
            bus.publish(Topics.FOREGROUND_SERVICE_STOP_REQUESTED, AlarmNotificationContent.EXPIRE_OWNER, CAPABILITY_ID)
        }
        bus.subscribe(Topics.ALARM_CANCEL_SCHEDULED_REQUESTED, CAPABILITY_ID) {
            AlarmForegroundService.cancelScheduledAlarm(context)
        }
        bus.subscribe(Topics.ALARM_DELAY_START_REQUESTED, CAPABILITY_ID) { req: AlarmDelayStartRequest ->
            claimTimerNotification(AlarmNotificationContent.delay(req.taskName, req.delaySecs, clock.nowEpochMillis()))
        }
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
        bus.publish(
            Topics.FOREGROUND_SERVICE_START_REQUESTED,
            ForegroundServiceRequest(
                ownerId = AlarmNotificationContent.TIMER_OWNER,
                type = ForegroundServiceType.SPECIAL_USE,
                content = content,
            ),
            CAPABILITY_ID,
        )
    }

    private suspend fun releaseTimerNotification() {
        bus.publish(Topics.FOREGROUND_SERVICE_STOP_REQUESTED, AlarmNotificationContent.TIMER_OWNER, CAPABILITY_ID)
    }

    private companion object {
        const val CAPABILITY_ID = "alarm-ringer"
        const val TAG = "SchedulerAlarm"
    }
}
