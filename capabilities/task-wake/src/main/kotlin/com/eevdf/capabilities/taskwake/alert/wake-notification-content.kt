package com.eevdf.capabilities.taskwake

import com.eevdf.kernel.eventbus.NotificationAction
import com.eevdf.kernel.eventbus.NotificationActivityTarget
import com.eevdf.kernel.eventbus.NotificationContent
import com.eevdf.kernel.eventbus.NotificationIconKind
import com.eevdf.kernel.eventbus.NotificationImportance

/**
 * What the scheduled-wake notices say, as plain data. It replaces `WakeNotifier`, which built and
 * posted them itself: the coordinator now sends [NotificationContent] to the `notification`
 * capability over the bus (`notification.post-requested`) and takes one down with
 * `notification.cancel-requested`.
 *
 * These notices stand in for the preempt card while the app is not on screen: a wake was missed while the
 * phone was off, or could not be honoured. Tapping one opens the app; the wake coordinator hears the app come
 * to the foreground (`app.foreground-changed`) and puts the card up there. A notice is NOT persistent: it goes
 * away when tapped and when the wake is cleared.
 *
 * A wake that comes due in time with the app closed is not a notice but a full alert ([alert]): it holds the
 * process, lights the screen and rings the wake's profile, the way an expired timer does.
 *
 * Channel id, name, description, notification id (the task id's hash) and wording are the ones
 * `WakeNotifier` used. The channel keeps the system's default sound, as before.
 */
internal object WakeNotificationContent {

    private const val CHANNEL_ID = "task_wake"
    private const val ALERT_CHANNEL_ID = "task_wake_alert"
    private const val ALERT_ID = 3101
    private const val DISMISS_REQUEST_CODE = 41
    private const val PAUSE_REQUEST_CODE = 43
    private const val FULL_SCREEN_REQUEST_CODE = 42

    /** The notification id for a task — one notice per task, so a new notice replaces the old. */
    fun idOf(taskId: String): Int = taskId.hashCode()

    fun missed(taskId: String, taskName: String, targetEpochMs: Long) =
        of(taskId, "Missed wake: $taskName", "Was due ${WakeRules.formatTarget(targetEpochMs)}")

    /** A wake that could not be honoured (its task is queued or hidden). Nothing to open it for: just say so. */
    fun notice(taskId: String, title: String, text: String) = of(taskId, title, text)

    /**
     * The preempt alert while the app is closed: the claim's notification on `foreground-service`, so the
     * process stays alive and the wake profile can ring. Ongoing until the card is answered; its Dismiss
     * button answers the card, and — when [fullScreen] — it takes over the screen the way the expired-timer
     * alert does. The channel is silent: sound and vibration come from `sound` / `vibration`, per profile.
     * One alert at a time, so a fixed id; a new one replaces the old.
     */
    fun alert(
        taskId: String, title: String, text: String, suppressBanner: Boolean, fullScreen: Boolean,
        pause: Boolean = false,
    ) = NotificationContent(
        id = ALERT_ID,
        channelId = ALERT_CHANNEL_ID,
        channelName = "Preempt alert",
        importance = NotificationImportance.HIGH,
        title = title,
        text = text,
        icon = NotificationIconKind.ALARM,
        ongoing = true,
        autoCancel = false,
        opensApp = true,
        silent = suppressBanner,
        showBadge = true,
        alarmCategory = true,
        publicOnLockScreen = true,
        channelDescription = "A wake or a deadline / realtime task wants to preempt the current task",
        channelAudible = false,
        // A class END alert ([pause]) offers Yield — what it is for — instead of Dismiss; Dismiss stays on the lock-screen page.
        action = if (pause) NotificationAction(
            label = "Yield",
            receiverClassName = WakeActionReceiver::class.java.name,
            intentAction = WakeActionReceiver.ACTION_PAUSE,
            requestCode = PAUSE_REQUEST_CODE,
        ) else NotificationAction(
            label = "Dismiss",
            receiverClassName = WakeActionReceiver::class.java.name,
            intentAction = WakeActionReceiver.ACTION_DISMISS,
            requestCode = DISMISS_REQUEST_CODE,
        ),
        fullScreen = if (fullScreen) NotificationActivityTarget(
            className = WakeAlertActivity::class.java.name,
            stringExtras = mapOf(WakeAlertActivity.EXTRA_TASK_ID to taskId),
            requestCode = FULL_SCREEN_REQUEST_CODE,
        ) else null,
    )

    private fun of(taskId: String, title: String, text: String) = NotificationContent(
        id = idOf(taskId),
        channelId = CHANNEL_ID,
        channelName = "Scheduled wake",
        importance = NotificationImportance.HIGH,
        title = title,
        text = text,
        icon = NotificationIconKind.ALARM,
        ongoing = false,
        autoCancel = true,
        opensApp = true,
        alarmCategory = true,
        showBadge = true,
        channelDescription = "A task's scheduled wake came due, or was missed",
        channelAudible = true,
    )
}
