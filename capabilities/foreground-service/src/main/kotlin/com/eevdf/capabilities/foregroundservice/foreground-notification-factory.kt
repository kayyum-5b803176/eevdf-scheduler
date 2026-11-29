package com.eevdf.capabilities.foregroundservice

import android.app.Notification
import android.content.Context
import com.eevdf.kernel.eventbus.NotificationContent

/**
 * The one thing this capability needs from "whoever knows what notifications look like": turn a claim's
 * plain-data [NotificationContent] into the finished [Notification] that `startForeground()` requires.
 *
 * A `Notification` is an Android object and cannot travel on the bus (the kernel has no Android types), and
 * Android requires the service itself to hand it over in-process — so this is a function call, not a message.
 * But it is a call through THIS interface: this capability does not import the `notification` capability
 * (or any other). The composition layer, which knows every capability, supplies the implementation.
 *
 * Replacing how notifications are built never touches this capability, and this capability never touches that.
 */
fun interface ForegroundNotificationFactory {
    fun build(context: Context, content: NotificationContent): Notification
}
