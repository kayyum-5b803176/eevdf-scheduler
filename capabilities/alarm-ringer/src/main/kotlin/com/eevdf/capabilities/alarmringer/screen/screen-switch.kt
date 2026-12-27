package com.eevdf.capabilities.alarmringer

import android.content.Context
import android.content.Intent
import com.eevdf.kernel.clock.Clock
import com.eevdf.kernel.eventbus.EventBus
import com.eevdf.kernel.eventbus.NotificationContent
import com.eevdf.kernel.network.CoreRouter

/**
 * The switch of the `screen/` folder (7.41.0): the ONLY file of this folder that another folder of alarm-ringer may use. The alarm
 * page, its YAML host, the overlay tracker and the notification content stay behind it. Nothing here goes over the network.
 */
internal object ScreenSwitch {

    // The claim owners and notification ids of the timer and the expired alarm.
    const val TIMER_OWNER = AlarmNotificationContent.TIMER_OWNER
    const val EXPIRE_OWNER = AlarmNotificationContent.EXPIRE_OWNER
    const val ID_EXPIRE = AlarmNotificationContent.ID_EXPIRE
    const val ID_MISSED = AlarmNotificationContent.ID_MISSED

    /** The countdown notification's content. */
    fun timer(taskName: String, remainingSecs: Long, nowMs: Long): NotificationContent =
        AlarmNotificationContent.timer(taskName, remainingSecs, nowMs)

    /** Registers what this folder answers on the packet network (7.46.0): `timer.show`, `timer.hide`, `delay.show`, `expired.hide`, `missed.hide`, and hears `screen.changed`. */
    fun serve(bus: EventBus, net: CoreRouter, clock: Clock) = ScreenEndpoints(bus, net, clock).serve()

    /** The silent "Missed timer" notice. */
    fun missed(taskName: String, dueEpochMs: Long): NotificationContent = AlarmNotificationContent.missed(taskName, dueEpochMs)

    /** The "Timer expired" notification's content. */
    fun expired(taskName: String, nowMs: Long, suppressBanner: Boolean, attachFullScreenIntent: Boolean): NotificationContent =
        AlarmNotificationContent.expired(taskName, nowMs, suppressBanner, attachFullScreenIntent)

    /** A due time as text. */
    fun formatDue(ms: Long): String = AlarmNotificationContent.formatDue(ms)

    /** Is the app on the screen, as last reported? */
    val appOnScreen: Boolean get() = AppOnScreen.now

    /** Is the alarm page on screen (the overlay tracker's answer)? */
    val overlayShowing: Boolean get() = AlarmOverlayTracker.isShowing

    /** Is the alarm activity actually showing? */
    val activityShowing: Boolean get() = AlarmActivity.isShowing

    /** The Intent that opens the alarm page for [taskName]. */
    fun activityIntent(context: Context, taskName: String): Intent = AlarmActivity.createIntent(context, taskName)
}
