package com.eevdf.capabilities.callautoswitch

import android.content.Context
import com.eevdf.kernel.eventbus.EventBus
import com.eevdf.kernel.eventbus.Topics

/**
 * Subscribes to the 2 overlay command topics and records whether a call is in progress, for the hover bubble.
 *
 * `task-list-screen`'s `CallSwitchDelegate` and [CallSwitchService] publish `Topics.OVERLAY_CALL_STARTED_REQUESTED` /
 * `OVERLAY_CALL_ENDED_REQUESTED`; this is the one subscriber. Until 6.67.0 it started and stopped the bubble's overlay
 * service. The bubble is now drawn by [BubbleAccessibilityService], which the system keeps running while it is enabled,
 * so there is nothing to start: this only keeps [BubbleCallState] current, and the service shows or hides the bubble
 * from it (it also checks the bubble is switched on, so the preference is read live, not once at call start).
 *
 * It is built when the process starts, before any receiver or service can publish — which is why the state lives
 * here and not in the accessibility service, whose connection can come a moment after a call-started event.
 */
class OverlayCommandHandler(
    @Suppress("unused") private val context: Context,
    private val bus: EventBus,
) {
    init {
        bus.subscribe(Topics.OVERLAY_CALL_STARTED_REQUESTED, CAPABILITY_ID) {
            BubbleCallState.setActive(true)
        }
        bus.subscribe(Topics.OVERLAY_CALL_ENDED_REQUESTED, CAPABILITY_ID) {
            BubbleCallState.setActive(false)
        }
    }

    private companion object {
        const val CAPABILITY_ID = "call-autoswitch"
    }
}
