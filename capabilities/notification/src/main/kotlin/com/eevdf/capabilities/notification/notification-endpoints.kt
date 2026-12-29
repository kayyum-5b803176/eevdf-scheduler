package com.eevdf.capabilities.notification

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import com.eevdf.kernel.eventbus.CapabilityStart
import com.eevdf.kernel.network.Address
import com.eevdf.kernel.network.CoreRouter
import com.eevdf.kernel.network.EndpointHandler
import com.eevdf.kernel.network.Fields
import com.eevdf.kernel.network.toNotificationContent

/** What this capability answers (bus v2 since 7.94.0). When it answers, Android has the notification, or has taken it away. Made at process start. */
class NotificationEndpoints(private val appContext: Context, net: CoreRouter) : CapabilityStart {

    private val shown: NotificationManager get() = appContext.getSystemService(NotificationManager::class.java)

    init {
        // a NotificationContent as fields → the finished notification, shown to nobody. For the foreground service: Android takes that one only
        // from the service itself. An Android object, so this answer stays inside the app.
        net.serve(CREATE, FILE, EndpointHandler<Fields, Notification> { f -> NotificationContentBuilder.build(appContext, f.toNotificationContent()) })
        // a NotificationContent as fields → {}. The same id again replaces what it shows. Without the permission Android shows nothing, and does not complain.
        net.serve(POST, FILE, EndpointHandler<Fields, Unit> { f ->
            val content = f.toNotificationContent()
            shown.notify(content.id, NotificationContentBuilder.build(appContext, content))
        })
        // {id} → {}: fine when there is none. {all: true} → {}: every one, for the shutdown.
        net.serve(CANCEL, FILE, EndpointHandler<Fields, Unit> { f -> if (f.booleanOr("all", false)) shown.cancelAll() else shown.cancel(f.long("id").toInt()) })
        // {id, channel} → {showing, enabled, importance}: is it on the phone now, are notifications allowed, how loud is its channel (-1 = no such channel)
        net.serve(READ, FILE, EndpointHandler<Fields, Fields> { f ->
            val id = f.long("id").toInt()
            Fields.of(
                "showing" to shown.activeNotifications.any { it.id == id },
                "enabled" to shown.areNotificationsEnabled(),
                "importance" to (shown.getNotificationChannel(f.string("channel"))?.importance ?: -1),
            )
        })
    }

    private companion object {
        const val FILE = "notification-endpoints.kt"
        val CREATE = Address("notification", "create")
        val POST = Address("notification", "post")
        val CANCEL = Address("notification", "cancel")
        val READ = Address("notification", "read")
    }
}
