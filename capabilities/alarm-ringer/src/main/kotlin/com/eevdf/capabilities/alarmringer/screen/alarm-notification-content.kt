package com.eevdf.capabilities.alarmringer

import com.eevdf.kernel.eventbus.NotificationActivityTarget
import com.eevdf.kernel.eventbus.NotificationAction
import com.eevdf.kernel.eventbus.NotificationContent
import com.eevdf.kernel.eventbus.NotificationIconKind
import com.eevdf.kernel.eventbus.NotificationImportance

/**
 * What the timer's notifications say, as plain data. alarm-ringer decides the
 * wording and the ids; the `notification` capability turns this into the real
 * platform notification. Channel ids, names and notification ids are the ones
 * the old in-service builders used, so users' channel settings carry over.
 */
internal object AlarmNotificationContent {

    /** The countdown / delay notification (the foreground-service claim's slot). */
    const val ID_ONGOING = 3000

    /** The timer-expired alarm. */
    const val ID_EXPIRE = 3001

    /** The silent "missed timer" notice after a boot: one at a time, so a fixed id; a new one replaces the old. */
    const val ID_MISSED = 3002

    const val CHANNEL_TIMER = "eevdf_timer_fg_channel"
    const val CHANNEL_DELAY = "eevdf_delay_fg_channel"
    const val CHANNEL_ALARM = "eevdf_alarm_fg_channel_v2"

    /** The owner id of the countdown/delay claim on `foreground-service`. */
    const val TIMER_OWNER = "alarm-timer"

    /** The owner id of the expired-alarm claim on `foreground-service`. */
    const val EXPIRE_OWNER = "alarm-expired"

    private const val STOP_REQUEST_CODE = 20
    private const val FULL_SCREEN_REQUEST_CODE = 30

    fun timer(taskName: String, remainingSecs: Long, nowMs: Long) = NotificationContent(
        id = ID_ONGOING,
        channelId = CHANNEL_TIMER,
        channelName = "Task Timer",
        importance = NotificationImportance.LOW,
        title = taskName,
        text = "Time remaining",
        icon = NotificationIconKind.TIMER,
        ongoing = true,
        opensApp = true,
        silent = true,
        showBadge = true,
        chronometerEpochMs = nowMs + remainingSecs.coerceAtLeast(1L) * 1000L,
        chronometerCountDown = true,
        atOnce = true,
    )

    /**
     * A timer that ran out while the phone was off or the app was not running, found after a boot. Never an alarm: no
     * sound, vibration, banner or lock-screen page. Tapping it opens the app, which finishes the run and rings once.
     */
    fun missed(taskName: String, dueEpochMs: Long) = NotificationContent(
        id = ID_MISSED,
        channelId = CHANNEL_TIMER,
        channelName = "Task Timer",
        importance = NotificationImportance.LOW,
        title = "Missed timer: $taskName",
        text = "Was due ${formatDue(dueEpochMs)}",
        icon = NotificationIconKind.TIMER,
        ongoing = false,
        autoCancel = true,
        opensApp = true,
        silent = true,
        showBadge = true,
    )

    /** Same wording as a missed wake's "Was due …", so the two notices read alike. */
    internal fun formatDue(ms: Long): String =
        java.text.SimpleDateFormat("EEE d MMM yyyy HH:mm:ss", java.util.Locale.getDefault()).format(java.util.Date(ms))

    fun delay(taskName: String, delaySecs: Long, nowMs: Long) = NotificationContent(
        id = ID_ONGOING,
        channelId = CHANNEL_DELAY,
        channelName = "Notification Delay",
        importance = NotificationImportance.LOW,
        title = "Starting soon — $taskName",
        text = "Timer begins in",
        icon = NotificationIconKind.TIMER,
        ongoing = true,
        opensApp = true,
        silent = true,
        showBadge = true,
        chronometerEpochMs = nowMs + delaySecs.coerceAtLeast(1L) * 1000L,
        chronometerCountDown = true,
        atOnce = true,
    )

    fun expired(
        taskName: String,
        nowMs: Long,
        suppressBanner: Boolean,
        attachFullScreenIntent: Boolean,
    ) = NotificationContent(
        id = ID_EXPIRE,
        channelId = CHANNEL_ALARM,
        channelName = "Timer Expired",
        importance = NotificationImportance.HIGH,
        title = "Timer expired",
        text = taskName,
        icon = NotificationIconKind.TIMER,
        ongoing = true,
        opensApp = true,
        silent = suppressBanner,
        showBadge = true,
        chronometerEpochMs = nowMs,          // counts UP from now — elapsed time
        chronometerCountDown = false,
        alarmCategory = true,
        publicOnLockScreen = true,
        action = NotificationAction(
            label = "Stop",
            receiverClassName = RingSwitch.STOP_RECEIVER.name,
            intentAction = RingSwitch.ACTION_TIMER_EXPIRED,
            requestCode = STOP_REQUEST_CODE,
        ),
        fullScreen = if (attachFullScreenIntent) {
            NotificationActivityTarget(
                className = AlarmActivity::class.java.name,
                stringExtras = mapOf(AlarmActivity.EXTRA_TASK_NAME to taskName),
                requestCode = FULL_SCREEN_REQUEST_CODE,
            )
        } else null,
        atOnce = true,
    )
}
