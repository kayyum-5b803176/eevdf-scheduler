package com.eevdf.capabilities.notification

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import androidx.core.app.NotificationCompat
import com.eevdf.kernel.eventbus.NotificationContent
import com.eevdf.kernel.eventbus.NotificationIconKind
import com.eevdf.kernel.eventbus.NotificationImportance

/**
 * Turns the plain data that travels on the bus ([NotificationContent]) into a
 * platform [Notification], creating its channel first. This is the single
 * place in the app that decides what a notification looks like; requesters
 * never name an icon resource, a channel setting or a PendingIntent.
 *
 * BUILD ONLY — it never posts. Posting is [NotificationPostHandler] (bus), or
 * `startForeground()` in the foreground-service capability's service, which
 * Android requires to be called by the service itself.
 */
object NotificationContentBuilder {

    fun build(context: Context, content: NotificationContent): Notification {
        NotificationChannelManager.ensureChannel(
            context = context,
            channelId = content.channelId,
            name = content.channelName,
            importance = importanceOf(content.importance),
        )
        val builder = NotificationCompat.Builder(context, content.channelId)
            .setSmallIcon(iconOf(content.icon))
            .setContentTitle(content.title)
            .setContentText(content.text)
            .setPriority(priorityOf(content.importance))
            .setOngoing(content.ongoing)
        if (content.opensApp) {
            context.packageManager.getLaunchIntentForPackage(context.packageName)?.let { launch ->
                builder.setContentIntent(
                    PendingIntent.getActivity(context, 0, launch, PendingIntent.FLAG_IMMUTABLE)
                )
            }
        }
        return builder.build()
    }

    private fun importanceOf(i: NotificationImportance): Int = when (i) {
        NotificationImportance.MIN     -> NotificationManager.IMPORTANCE_MIN
        NotificationImportance.LOW     -> NotificationManager.IMPORTANCE_LOW
        NotificationImportance.DEFAULT -> NotificationManager.IMPORTANCE_DEFAULT
        NotificationImportance.HIGH    -> NotificationManager.IMPORTANCE_HIGH
    }

    private fun priorityOf(i: NotificationImportance): Int = when (i) {
        NotificationImportance.MIN     -> NotificationCompat.PRIORITY_MIN
        NotificationImportance.LOW     -> NotificationCompat.PRIORITY_LOW
        NotificationImportance.DEFAULT -> NotificationCompat.PRIORITY_DEFAULT
        NotificationImportance.HIGH    -> NotificationCompat.PRIORITY_HIGH
    }

    private fun iconOf(kind: NotificationIconKind): Int = when (kind) {
        NotificationIconKind.TIMER -> R.drawable.ic_notification_timer
        NotificationIconKind.CALL  -> R.drawable.ic_notification_call
        NotificationIconKind.SYNC  -> android.R.drawable.stat_notify_sync
    }
}
