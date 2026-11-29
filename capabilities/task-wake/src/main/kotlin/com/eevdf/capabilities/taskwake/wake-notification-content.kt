package com.eevdf.capabilities.taskwake

import com.eevdf.kernel.eventbus.NotificationContent
import com.eevdf.kernel.eventbus.NotificationIconKind
import com.eevdf.kernel.eventbus.NotificationImportance

/**
 * What the scheduled-wake notices say, as plain data. It replaces `WakeNotifier`, which built and
 * posted them itself: the coordinator now sends [NotificationContent] to the `notification`
 * capability over the bus (`notification.post-requested`) and takes one down with
 * `notification.cancel-requested`.
 *
 * The notification stands in for the preempt card while the app is not on screen: a wake came due
 * in the background, or one was missed while the phone was off. Tapping it opens the app; the wake
 * coordinator hears the app come to the foreground (`app.foreground-changed`) and puts the card up
 * there. It is NOT persistent: it goes away when tapped and when the wake is cleared.
 *
 * Channel id, name, description, notification id (the task id's hash) and wording are the ones
 * `WakeNotifier` used. The channel keeps the system's default sound, as before.
 */
internal object WakeNotificationContent {

    private const val CHANNEL_ID = "task_wake"

    /** The notification id for a task — one notice per task, so a new notice replaces the old. */
    fun idOf(taskId: String): Int = taskId.hashCode()

    fun due(taskId: String, taskName: String) =
        of(taskId, "Wake: $taskName", "Open the app to preempt or dismiss")

    fun missed(taskId: String, taskName: String, targetEpochMs: Long) =
        of(taskId, "Missed wake: $taskName", "Was due ${WakeRules.formatTarget(targetEpochMs)}")

    /** A wake that could not be honoured (its task is queued or hidden). Nothing to open it for: just say so. */
    fun notice(taskId: String, title: String, text: String) = of(taskId, title, text)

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
