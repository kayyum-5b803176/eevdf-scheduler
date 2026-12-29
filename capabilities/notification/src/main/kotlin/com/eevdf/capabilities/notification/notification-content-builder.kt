package com.eevdf.capabilities.notification

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import com.eevdf.capabilities.navigationroutes.AppRoutes
import com.eevdf.kernel.eventbus.NotificationContent
import com.eevdf.kernel.eventbus.NotificationIconKind
import com.eevdf.kernel.eventbus.NotificationImportance

/**
 * Turns the plain data that travels on the bus ([NotificationContent]) into a
 * platform [Notification], creating its channel first. This is the single
 * place in the app that decides what a notification looks like; requesters
 * never name an icon resource, a channel setting or a PendingIntent.
 *
 * BUILD ONLY — it never posts. Posting is [NotificationEndpoints] (bus), or
 * `startForeground()` in a foreground service, which Android requires to be
 * called by the service itself; that service reaches this builder only through
 * the composition layer, never by import.
 */
object NotificationContentBuilder {

    private const val PI_FLAGS = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE

    fun build(context: Context, content: NotificationContent): Notification {
        NotificationChannelManager.ensureChannel(
            context = context,
            channelId = content.channelId,
            name = content.channelName,
            importance = importanceOf(content.importance),
            description = content.channelDescription,
            showBadge = content.showBadge,
            audible = content.channelAudible,
        )
        val builder = NotificationCompat.Builder(context, content.channelId)
            .setSmallIcon(iconOf(content.icon))
            .setContentTitle(content.title)
            .setContentText(content.text)
            .setPriority(priorityOf(content.importance))
            .setOngoing(content.ongoing)
            .setAutoCancel(content.autoCancel)

        if (content.silent) builder.setSilent(true)
        if (content.atOnce) builder.setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)

        content.chronometerEpochMs?.let { whenMs ->
            builder.setWhen(whenMs).setShowWhen(true).setUsesChronometer(true)
            if (content.chronometerCountDown) builder.setChronometerCountDown(true)
        }

        if (content.alarmCategory) builder.setCategory(NotificationCompat.CATEGORY_ALARM)
        if (content.publicOnLockScreen) builder.setVisibility(NotificationCompat.VISIBILITY_PUBLIC)

        if (content.opensApp) {
            val open = AppRoutes.main(context).apply { flags = Intent.FLAG_ACTIVITY_SINGLE_TOP }
            builder.setContentIntent(PendingIntent.getActivity(context, content.id, open, PI_FLAGS))
        }

        content.action?.let { action ->
            val send = Intent().setClassName(context.packageName, action.receiverClassName)
                .apply { this.action = action.intentAction }
            builder.addAction(
                android.R.drawable.ic_media_pause,
                action.label,
                PendingIntent.getBroadcast(context, action.requestCode, send, PI_FLAGS),
            )
        }

        content.fullScreen?.let { target ->
            val screen = Intent().setClassName(context.packageName, target.className).apply {
                target.stringExtras.forEach { (k, v) -> putExtra(k, v) }
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_USER_ACTION
            }
            builder.setFullScreenIntent(
                PendingIntent.getActivity(context, target.requestCode, screen, PI_FLAGS),
                true,
            )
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
        NotificationImportance.HIGH    -> NotificationCompat.PRIORITY_MAX
    }

    private fun iconOf(kind: NotificationIconKind): Int = when (kind) {
        NotificationIconKind.TIMER -> R.drawable.ic_notification_timer
        NotificationIconKind.CALL  -> R.drawable.ic_notification_call
        NotificationIconKind.SYNC  -> android.R.drawable.stat_notify_sync
        NotificationIconKind.ALARM -> android.R.drawable.ic_lock_idle_alarm
    }
}
