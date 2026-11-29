package com.eevdf.capabilities.alarmringer

import android.content.Context
import android.util.Log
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
 * AlarmManager scheduling stays with [AlarmScheduler]; the expiry alarm itself
 * (wake lock, ring decision, expired notification) stays in
 * [AlarmForegroundService].
 */
class AlarmCommandHandler(
    private val context: Context,
    private val bus: EventBus,
    private val clock: Clock,
) {
    init {
        bus.subscribe(Topics.ALARM_TIMER_START_REQUESTED, CAPABILITY_ID) { req: AlarmTimerStartRequest ->
            AlarmScheduler.schedule(context, req.taskName, req.alarmSecs, req.taskType)
            claimTimerNotification(AlarmNotificationContent.timer(req.taskName, req.remainingSecs, clock.nowEpochMillis()))
        }
        bus.subscribe(Topics.ALARM_TIMER_PAUSE_REQUESTED, CAPABILITY_ID) {
            AlarmForegroundService.timerPause(context)
            releaseTimerNotification()
        }
        bus.subscribe(Topics.ALARM_TIMER_EXPIRE_REQUESTED, CAPABILITY_ID) { req: AlarmTimerExpireRequest ->
            // Start the alarm service first so the process always has a foreground service,
            // then release the countdown, which the expired notification replaces.
            AlarmForegroundService.timerExpire(context, req.taskName, req.taskType)
            releaseTimerNotification()
        }
        bus.subscribe(Topics.ALARM_STOP_REQUESTED, CAPABILITY_ID) {
            AlarmForegroundService.stopAlarm(context)
        }
        bus.subscribe(Topics.ALARM_CANCEL_SCHEDULED_REQUESTED, CAPABILITY_ID) {
            AlarmForegroundService.cancelScheduledAlarm(context)
        }
        bus.subscribe(Topics.ALARM_DELAY_START_REQUESTED, CAPABILITY_ID) { req: AlarmDelayStartRequest ->
            claimTimerNotification(AlarmNotificationContent.delay(req.taskName, req.delaySecs, clock.nowEpochMillis()))
        }
        bus.subscribe(Topics.FOREGROUND_SERVICE_REFUSED, CAPABILITY_ID) { owner ->
            // Android refused to keep the countdown alive in the background. The timer and its
            // AlarmManager alarm are unaffected; only the ongoing notification is missing.
            if (owner == AlarmNotificationContent.TIMER_OWNER) {
                Log.w(TAG, "Countdown notification refused by Android (foreground-service.refused)")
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
