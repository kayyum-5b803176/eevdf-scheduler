package com.eevdf.capabilities.alarmringer

import com.eevdf.kernel.clock.Clock
import com.eevdf.kernel.eventbus.EventBus
import com.eevdf.kernel.eventbus.ForegroundServiceRequest
import com.eevdf.kernel.eventbus.ForegroundServiceType
import com.eevdf.kernel.eventbus.NotificationContent
import com.eevdf.kernel.eventbus.Topics
import com.eevdf.kernel.network.Address
import com.eevdf.kernel.network.CoreRouter
import com.eevdf.kernel.network.EndpointHandler
import com.eevdf.kernel.network.Fields

/**
 * What the `screen/` folder answers on the packet network (7.46.0): show or hide the countdown and delay notifications, let go of the
 * expired alarm's notification, and withdraw the "Missed timer" notice. The command handler says what it wants with flat [Fields]; the
 * content is built here and the claims on `foreground-service` leave from this folder's switch. Registered through [ScreenSwitch.serve].
 * All are critical (the manifest's `serves`).
 */
internal class ScreenEndpoints(
    private val bus: EventBus,
    private val net: CoreRouter,
    private val clock: Clock,
) {
    private val claims = ClaimLine(net, "screen", "screen-endpoints.kt")

    fun serve() {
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
            bus.publish(Topics.NOTIFICATION_CANCEL_REQUESTED, AlarmNotificationContent.ID_MISSED, "alarm-ringer")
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
        val SHOW_TIMER = Address("alarm-ringer", "screen", "show-timer")
        val SHOW_DELAY = Address("alarm-ringer", "screen", "show-delay")
        val HIDE_TIMER = Address("alarm-ringer", "screen", "hide-timer")
        val HIDE_EXPIRED = Address("alarm-ringer", "screen", "hide-expired")
        val CANCEL_MISSED = Address("alarm-ringer", "screen", "cancel-missed")
    }
}
