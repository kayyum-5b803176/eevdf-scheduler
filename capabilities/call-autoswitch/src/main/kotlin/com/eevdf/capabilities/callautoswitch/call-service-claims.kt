package com.eevdf.capabilities.callautoswitch

import com.eevdf.kernel.eventbus.EventBus
import com.eevdf.kernel.eventbus.ForegroundServiceRequest
import com.eevdf.kernel.eventbus.ForegroundServiceType
import com.eevdf.kernel.eventbus.NotificationContent
import com.eevdf.kernel.eventbus.NotificationIconKind
import com.eevdf.kernel.eventbus.NotificationImportance
import com.eevdf.kernel.eventbus.ServiceLaunch
import com.eevdf.kernel.eventbus.Topics

/**
 * How [CallSwitchService] and [BubbleOverlayService] stay alive while a call is handled.
 *
 * Neither service is a foreground service any more and neither builds a notification. Whoever
 * wants one of them to run sends a claim on the `foreground-service` capability over the bus,
 * with the notification as plain data and the service to start as [ServiceLaunch]; the process
 * becomes foreground first, then `foreground-service` starts the worker inside it. The worker
 * releases its claim when it is destroyed.
 *
 * Notification ids, channel ids, names, importance and wording are the ones the services used.
 */
internal object CallServiceClaims {

    const val OWNER_SWITCH = "call-switch"
    const val OWNER_BUBBLE = "call-bubble"

    private const val CAPABILITY_ID = "call-autoswitch"

    private val switchNotification = NotificationContent(
        id = 9_003,
        channelId = "eevdf_callswitch_channel",
        channelName = "Call Switch",
        importance = NotificationImportance.MIN,
        title = "Scheduler – call task switch",
        text = "Handling call…",
        icon = NotificationIconKind.CALL,
        ongoing = false,
    )

    private val bubbleNotification = NotificationContent(
        id = 9_002,
        channelId = "eevdf_bubble_channel",
        channelName = "Call Bubble",
        importance = NotificationImportance.MIN,
        title = "Scheduler – call bubble active",
        text = "Tap the bubble to switch between call task and current task",
        icon = NotificationIconKind.CALL,
        ongoing = true,
    )

    /** Run [CallSwitchService] with [action] (CALL_STARTED or CALL_ENDED) once it is kept alive. */
    suspend fun requestCallSwitch(bus: EventBus, action: String) = bus.publish(
        Topics.FOREGROUND_SERVICE_START_REQUESTED,
        ForegroundServiceRequest(
            ownerId = OWNER_SWITCH,
            type = ForegroundServiceType.DATA_SYNC,
            content = switchNotification,
            launch = ServiceLaunch(CallSwitchService::class.java.name, action),
        ),
        CAPABILITY_ID,
    )

    /** Run [BubbleOverlayService] (a call began) once it is kept alive. */
    suspend fun requestBubble(bus: EventBus) = bus.publish(
        Topics.FOREGROUND_SERVICE_START_REQUESTED,
        ForegroundServiceRequest(
            ownerId = OWNER_BUBBLE,
            type = ForegroundServiceType.DATA_SYNC,
            content = bubbleNotification,
            launch = ServiceLaunch(BubbleOverlayService::class.java.name, BubbleOverlayService.ACTION_CALL_STARTED),
        ),
        CAPABILITY_ID,
    )

    /** Release a claim (the worker has finished). Safe if it is not held. */
    suspend fun release(bus: EventBus, owner: String) =
        bus.publish(Topics.FOREGROUND_SERVICE_STOP_REQUESTED, owner, CAPABILITY_ID)
}
