package com.eevdf.capabilities.callautoswitch

import android.content.Context
import android.content.SharedPreferences
import com.eevdf.capabilities.settingsstorage.contract.AutoSwitchPrefs
import com.eevdf.kernel.eventbus.BubbleWanted
import com.eevdf.kernel.eventbus.EventBus
import com.eevdf.kernel.eventbus.Topics
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * The hover bubble's BRAIN (6.83.0): it decides what the bubble should be and reacts to what happens to it. It draws
 * nothing — the window, drag, snapping, keyboard and app-in-front checks all live in the `accessibility` capability, which
 * it talks to with two plain messages:
 *
 *   • out: `accessibility.bubble-wanted` — "a bubble, green or blue dot, only over these apps" or "no bubble". Published
 *     only when the wish CHANGES (a repeat costs nothing). It is retained on the bus, so a service that connects after a
 *     call started still gets it.
 *   • in:  `accessibility.bubble-tapped` → [BubbleTapHandler] (flips the call-switch mode); `accessibility.bubble-visible-changed`
 *     → on "appeared", announce `overlay.shown` for the call task.
 *
 * What changes the wish: a call starting / ending (`overlay.call-*-requested`), a tap (the saved call-switch mode, which is the
 * dot colour: green = switching on, blue = off — see [CallSwitchFlow]), and the Auto Switch settings (bubble on / off, app list).
 *
 * It is built when the process starts, before any receiver or service can publish, so no call event is missed.
 */
class OverlayCommandHandler(
    private val context: Context,
    private val bus: EventBus,
    private val callSwitch: CallSwitchHandler,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val tapHandler = BubbleTapHandler(
        context = context,
        scope = scope,
        onTap = { callSwitch.onBubbleTapped() },
        afterTap = { publishWanted() },
    )
    private val lock = Mutex()

    private var callActive = false
    private var lastWanted: BubbleWanted? = null

    /** Held in a field: SharedPreferences keeps its listeners weakly, so a local one would be collected. */
    private val prefsListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == AutoSwitchPrefs.KEY_BUBBLE_ENABLED || key == AutoSwitchPrefs.KEY_BUBBLE_APP_LIST) {
            scope.launch { publishWanted() }
        }
    }

    init {
        bus.subscribe(Topics.OVERLAY_CALL_STARTED_REQUESTED, CAPABILITY_ID) {
            lock.withLock { callActive = true }
            publishWanted()
        }
        bus.subscribe(Topics.OVERLAY_CALL_ENDED_REQUESTED, CAPABILITY_ID) {
            lock.withLock { callActive = false }
            publishWanted()
        }

        // What a tap does is the call logic's business.
        bus.subscribe(Topics.ACCESSIBILITY_BUBBLE_TAPPED, CAPABILITY_ID) { tapHandler.onBubbleTapped() }

        // The bubble really appeared: announce `overlay.shown` for the call task, once per genuine show.
        bus.subscribe(Topics.ACCESSIBILITY_BUBBLE_VISIBLE_CHANGED, CAPABILITY_ID) { shown ->
            if (shown) onBubbleShown()
        }

        AutoSwitchPrefs.registerChangeListener(context, prefsListener)
    }

    /** Computes the wish from what is known and publishes it only if it differs from the last one sent. */
    private suspend fun publishWanted() {
        val switchOn = callSwitch.isSwitchOn()   // the saved mode, asked over the bus — before the lock, it is a bus round trip
        lock.withLock {
            val wanted = BubbleWanted(
                wanted = callActive && AutoSwitchPrefs.isBubbleEnabled(context),
                switchOn = switchOn,
                onlyApps = AutoSwitchPrefs.getBubbleAppList(context),
            )
            if (wanted == lastWanted) return
            lastWanted = wanted
            bus.publish(Topics.ACCESSIBILITY_BUBBLE_WANTED, wanted, CAPABILITY_ID)
        }
    }

    private suspend fun onBubbleShown() {
        val state = bus.request(Topics.TIMER_STATE_REQUESTED, Unit, CAPABILITY_ID) ?: return
        val taskId = state.taskId
        if (taskId != null && state.interruptSlot == AutoSwitchPrefs.getCallSlot(context)) {
            bus.publish(Topics.OVERLAY_SHOWN, taskId, CAPABILITY_ID)
        }
    }

    private companion object {
        const val CAPABILITY_ID = "call-autoswitch"
    }
}
