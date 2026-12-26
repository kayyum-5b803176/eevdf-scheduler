package com.eevdf.capabilities.callautoswitch

import com.eevdf.kernel.eventbus.CapabilityManifest
import com.eevdf.kernel.eventbus.RequestTopic
import com.eevdf.kernel.eventbus.Topic
import com.eevdf.kernel.eventbus.Topics
import com.eevdf.kernel.network.Address

object CallAutoswitchManifest : CapabilityManifest {
    override val capabilityId = "call-autoswitch"
    override val publishes: Set<Topic<*>> = setOf(
        Topics.OVERLAY_SHOWN,
        Topics.PHONE_CALL_STATE_CHANGED,
        // The bubble's lifecycle: task-list-screen's call events come in, OverlayCommandHandler turns them into the
        // retained wish for `accessibility` (which draws the bubble) — v6.83.0.
        Topics.OVERLAY_CALL_STARTED_REQUESTED,
        Topics.OVERLAY_CALL_ENDED_REQUESTED,
        Topics.ACCESSIBILITY_BUBBLE_WANTED,
        // Everything it wants done to tasks is a REQUEST to the timer owner (task-list-screen) — this capability
        // never writes tasks, the database, run time or alarms (6.68.0).
        Topics.TASK_SELECT_REQUESTED,
        Topics.TIMER_START_REQUESTED,
        Topics.TIMER_PAUSE_REQUESTED,
        // (it also ASKS timer.state-requested, and — v6.84.0 — the call-switch mode (now packet-network calls, see `calls`), which task-storage
        //  answers: the saved green / blue mode of the call switch; request topics)
    )
    override val subscribes: Set<Topic<*>> = setOf(
        Topics.OVERLAY_CALL_STARTED_REQUESTED,
        Topics.OVERLAY_CALL_ENDED_REQUESTED,
        // From `accessibility`: the bubble was tapped / really appeared.
        Topics.ACCESSIBILITY_BUBBLE_TAPPED,
        Topics.ACCESSIBILITY_BUBBLE_VISIBLE_CHANGED,
    )
    override val asks: Set<RequestTopic<*, *>> = setOf(
        Topics.ACCESSIBILITY_STATUS_REQUESTED,
        Topics.TIMER_STATE_REQUESTED,
    )
    override val calls: Set<Address> = setOf(
        // The saved call-switch mode, answered by task-storage (packet network, 7.32.0).
        Address("task-storage", "call-switch-mode.read"),
        Address("task-storage", "call-switch-mode.write"),
        // 7.70.0: the timer owner's answer and its three requests, as unicasts (they were bus v1 requests).
        Address("task-list-screen", "timer.read"),
        Address("task-list-screen", "timer.select"),
        Address("task-list-screen", "timer.start"),
        Address("task-list-screen", "timer.pause"),
    )
    // The folder (switch) that sends them: a packet leaves the `call-switch` switch only if it is listed here (7.33.0).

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
 * `OverlayCommandHandler` when `accessibility.bubble-visible-changed` says the bubble appeared (v6.83.0; before that from
 * the service itself), exactly once per genuine show transition (the window controller reports only real changes, so it
 * is not re-published on every visibility re-check). Payload is the
 * call task's id, taken from the timer owner's `timer.state-requested` answer. Consumed by
 * task-list-screen's `TaskViewModel._overlayShownTaskId` — see that
 * capability's `subscribeToOverlayShown` for why the corresponding "hidden"
 * transition is inferred from `PHONE_CALL_STATE_CHANGED` ENDED rather than a
 * second topic.
 */
