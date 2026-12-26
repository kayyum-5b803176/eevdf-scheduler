package com.eevdf.capabilities.callautoswitch

import android.content.Context
import com.eevdf.capabilities.settingsstorage.contract.AutoSwitchPrefs
import com.eevdf.kernel.eventbus.CallState
import com.eevdf.kernel.eventbus.EventBus
import com.eevdf.kernel.network.Address
import com.eevdf.kernel.network.CoreRouter
import com.eevdf.kernel.network.Node
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Android's side of the call switch: hands each genuine call start / end to [CallSwitchFlow], which asks the timer owner over
 * the event bus (see its KDoc for the exact requests). This capability never reads or writes a task, the database, run time or
 * an alarm.
 *
 * Calls arrive one start and one end at a time; [lock] keeps an end from overtaking its start.
 */
@Singleton
class CallSwitchHandler @Inject constructor(
    @ApplicationContext private val context: Context,
    private val bus: EventBus,
    private val net: CoreRouter,
) {

    private val lock = Mutex()

    /** This file's way onto the packet network: out through the `call-switch` switch of this capability's router. */
    private val port = net.port(NODE)

    /** The timer's owner, asked by unicast over the packet network (7.70.0). */
    private val timer: TimerOwner = PortTimerOwner(port)

    /** What is current and whether it runs, from the timer's owner; null when it does not answer. */
    suspend fun timerState() = timer.state()

    private val flow = CallSwitchFlow(
        bus = bus,
        store = PrefsCallReturnStore(context),
        callSlot = { AutoSwitchPrefs.getCallSlot(context) },
        detectionEnabled = { AutoSwitchPrefs.isCallDetectionEnabled(context) },
        switchOn = { isSwitchOn() },
        saveSwitchOn = { on -> port.call<Boolean, Boolean>(MODE_SET, on) },
        timer = timer,
    )

    /**
     * Is call switching on (the bubble's green)? The mode is saved in the database and asked over the packet network; a missing
     * answer (no route, failed, timed out) counts as on. With the bubble feature switched OFF the mode is ignored and calls switch as they always did — otherwise
     * a blue left behind would turn switching off with no bubble to turn it back on.
     */
    suspend fun isSwitchOn(): Boolean {
        if (!AutoSwitchPrefs.isBubbleEnabled(context)) return true
        return port.call<Unit, Boolean>(MODE, Unit).orNull() ?: true
    }

    /** A tap on the hover bubble. Runs under the same lock as the call events, so a tap never overlaps a switch in progress. */
    suspend fun onBubbleTapped() = lock.withLock { flow.onBubbleTapped() }

    /** Handles one call event. Suspends until the whole switch has been asked for (the caller keeps the process alive meanwhile). */
    suspend fun handle(state: CallState) = lock.withLock {
        when (state) {
            CallState.STARTED -> flow.onCallStarted()
            CallState.ENDED   -> flow.onCallEnded()
        }
    }

    private companion object {
        const val CAPABILITY_ID = "call-autoswitch"
        val NODE = Node("call-autoswitch", "call-switch-handler.kt")
        val MODE = Address("task-storage", "call-switch-mode.read")
        val MODE_SET = Address("task-storage", "call-switch-mode.write")
    }
}
