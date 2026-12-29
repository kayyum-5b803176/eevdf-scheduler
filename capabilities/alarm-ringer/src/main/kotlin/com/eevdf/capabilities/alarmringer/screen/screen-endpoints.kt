package com.eevdf.capabilities.alarmringer

import com.eevdf.kernel.clock.Clock
import com.eevdf.kernel.eventbus.ForegroundServiceRequest
import com.eevdf.kernel.eventbus.ForegroundServiceType
import com.eevdf.kernel.eventbus.NotificationContent
import com.eevdf.kernel.network.Address
import com.eevdf.kernel.network.CoreRouter
import com.eevdf.kernel.network.EndpointHandler
import com.eevdf.kernel.network.Fields
import com.eevdf.kernel.network.Multicasts
import com.eevdf.kernel.network.Node

/**
 * What the `screen/` folder answers on the packet network (7.46.0): show or hide the countdown and delay notifications, let go of the
 * expired alarm's notification, and withdraw the "Missed timer" notice. The command handler says what it wants with flat [Fields]; the
 * content is built here and the claims on `foreground-service` leave from this folder's switch. Registered through [ScreenSwitch.serve].
 * All are critical (the manifest's `serves`).
 */
internal class ScreenEndpoints(
    private val net: CoreRouter,
    private val clock: Clock,
) {
    private val claims = ClaimLine(net, "screen", "screen-endpoints.kt")
    private val port = net.port(Node("alarm-ringer", "screen", "screen-endpoints.kt"))

    fun serve() {
        // {on}: the app came on the screen or left it (bus v2 report of app-foreground, 7.80.5).
        net.serve(SCREEN_CHANGED, "screen-endpoints.kt", EndpointHandler<Fields, Unit> { f -> AppOnScreen.heard(f.sequence ?: 0L, f.boolean("on")) })
        net.subscribe(Multicasts.SCREEN_CHANGED, SCREEN_CHANGED)
        // {task, secs}: the countdown notification, as a claim on the shared foreground service (a second one updates it in place).
        net.serve(SHOW_TIMER, "screen-endpoints.kt", EndpointHandler<Fields, Unit> { f ->
            claimTimer(AlarmNotificationContent.timer(f.string("task"), f.long("secs"), clock.nowEpochMillis()))
        })
        // {task, secs}: the delay countdown, the same claim.
        net.serve(SHOW_DELAY, "screen-endpoints.kt", EndpointHandler<Fields, Unit> { f ->
            claimTimer(AlarmNotificationContent.delay(f.string("task"), f.long("secs"), clock.nowEpochMillis()))
        })
        // Lets go of the countdown claim. Safe if it is not held.
        net.serve(HIDE_TIMER, "screen-endpoints.kt", EndpointHandler<Fields, Unit> { _ ->
            claims.stop(AlarmNotificationContent.TIMER_OWNER)
            Unit
        })
        // Lets go of the expired alarm's claim, also when the worker service is not running. Safe if it is not held.
        net.serve(HIDE_EXPIRED, "screen-endpoints.kt", EndpointHandler<Fields, Unit> { _ ->
            claims.stop(AlarmNotificationContent.EXPIRE_OWNER)
            Unit
        })
        // Withdraws the silent "Missed timer" notice, if one is shown.
        net.serve(CANCEL_MISSED, "screen-endpoints.kt", EndpointHandler<Fields, Unit> { _ ->
            port.call<Fields, Unit>(NOTIFICATION_CANCEL, Fields.of("id" to AlarmNotificationContent.ID_MISSED))
            Unit
        })
    }

    private suspend fun claimTimer(content: NotificationContent) {
        claims.start(
            ForegroundServiceRequest(
                ownerId = AlarmNotificationContent.TIMER_OWNER,
                type = ForegroundServiceType.SPECIAL_USE,
                content = content,
            ),
        )
    }

    private companion object {
        val SCREEN_CHANGED = Address("alarm-ringer", "screen", "screen.changed")
        val SHOW_TIMER = Address("alarm-ringer", "screen", "timer.show")
        val SHOW_DELAY = Address("alarm-ringer", "screen", "delay.show")
        val HIDE_TIMER = Address("alarm-ringer", "screen", "timer.hide")
        val HIDE_EXPIRED = Address("alarm-ringer", "screen", "expired.hide")
        val NOTIFICATION_CANCEL = Address("notification", "cancel")
        val CANCEL_MISSED = Address("alarm-ringer", "screen", "missed.hide")
    }
}
