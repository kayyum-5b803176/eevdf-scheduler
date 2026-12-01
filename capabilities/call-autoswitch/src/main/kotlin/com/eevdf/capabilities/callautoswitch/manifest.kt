package com.eevdf.capabilities.callautoswitch

import com.eevdf.kernel.eventbus.CapabilityManifest
import com.eevdf.kernel.eventbus.Topic
import com.eevdf.kernel.eventbus.Topics

object CallAutoswitchManifest : CapabilityManifest {
    override val capabilityId = "call-autoswitch"
    override val publishes: Set<Topic<*>> = setOf(
        Topics.OVERLAY_SHOWN,
        Topics.PHONE_CALL_STATE_CHANGED,
        // The bubble's lifecycle (OverlayCommandHandler records it for BubbleAccessibilityService).
        Topics.OVERLAY_CALL_STARTED_REQUESTED,
        Topics.OVERLAY_CALL_ENDED_REQUESTED,
        // Everything it wants done to tasks is a REQUEST to the timer owner (task-list-screen) — this capability
        // never writes tasks, the database, run time or alarms (6.68.0).
        Topics.TASK_SELECT_REQUESTED,
        Topics.TIMER_START_REQUESTED,
        Topics.TIMER_PAUSE_REQUESTED,
        // (it also ASKS timer.state-requested, a request topic)
    )
    override val subscribes: Set<Topic<*>> = setOf(
        Topics.OVERLAY_CALL_STARTED_REQUESTED,
        Topics.OVERLAY_CALL_ENDED_REQUESTED,
        // The hover bubble's dot: is the call task the one running.
        Topics.TIMER_RUNNING_CHANGED,
        Topics.CURRENT_TASK_CHANGED,
    )

    override fun fallbackWhenUnavailable(topic: Topic<*>) {
        // If unavailable, no floating bubble appears and no automatic
        // task-switch happens on an incoming call. Nothing else degrades:
        // the user's currently running timer keeps running exactly as it
        // would have without auto-switch enabled at all, which is also what
        // happens when the user simply turns the feature off in settings.
    }
}

/**
 * RESOLVED — `OVERLAY_SHOWN` (was dead) is now published for real, from
 * `BubbleAccessibilityService` (via `BubbleWindowController.show()`), exactly once per genuine show
 * transition (`show()` returns early when the bubble is already on screen, so
 * it is not re-published on every visibility re-check). Payload is the
 * call task's id, taken from the timer owner's `timer.state-requested` answer. Consumed by
 * task-list-screen's `TaskViewModel._overlayShownTaskId` — see that
 * capability's `subscribeToOverlayShown` for why the corresponding "hidden"
 * transition is inferred from `PHONE_CALL_STATE_CHANGED` ENDED rather than a
 * second topic.
 */
