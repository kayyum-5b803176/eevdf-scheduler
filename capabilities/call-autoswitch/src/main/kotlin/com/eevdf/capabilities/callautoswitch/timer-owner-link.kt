package com.eevdf.capabilities.callautoswitch

import com.eevdf.kernel.eventbus.EventBus
import com.eevdf.kernel.eventbus.TaskSelectRequest
import com.eevdf.kernel.eventbus.TimerStateSnapshot
import com.eevdf.kernel.eventbus.Topics
import com.eevdf.kernel.network.Address
import com.eevdf.kernel.network.Port

/**
 * How [CallSwitchFlow] talks to the timer's owner (task-list-screen): the four things it asks of it. The flow does not know whether
 * they travel on bus v1 ([BusTimerOwner]) or as bus v2 unicasts ([PortTimerOwner], 7.70.0), so the flow and its tests stay as they were.
 * Every call is answered with what happened, never thrown: a missing owner is "no state" and an ignored request.
 */
internal interface TimerOwner {
    /** What is current and whether it runs; null when the owner does not answer. */
    suspend fun state(): TimerStateSnapshot?
    suspend fun select(request: TaskSelectRequest)
    suspend fun pause()
    suspend fun start()
}

/** The bus v1 way (the requests the owner has always answered). Kept for the flow's tests; the app uses [PortTimerOwner]. */
internal class BusTimerOwner(private val bus: EventBus) : TimerOwner {
    override suspend fun state(): TimerStateSnapshot? = bus.request(Topics.TIMER_STATE_REQUESTED, Unit, ID)
    override suspend fun select(request: TaskSelectRequest) { bus.publish(Topics.TASK_SELECT_REQUESTED, request, ID) }
    override suspend fun pause() { bus.publish(Topics.TIMER_PAUSE_REQUESTED, Unit, ID) }
    override suspend fun start() { bus.publish(Topics.TIMER_START_REQUESTED, Unit, ID) }
    private companion object { const val ID = "call-autoswitch" }
}

/**
 * The bus v2 way: one unicast per request, each answered when the owner has done it. The calls run one after another under the call
 * switch's lock, so "pause, then start" still happens in that order. An owner that does not answer leaves the request unanswered, as
 * before; the next state question shows it.
 */
internal class PortTimerOwner(private val port: Port) : TimerOwner {
    override suspend fun state(): TimerStateSnapshot? = port.call<Unit, TimerStateSnapshot>(STATE, Unit).orNull()
    override suspend fun select(request: TaskSelectRequest) { port.call<TaskSelectRequest, Unit>(SELECT, request) }
    override suspend fun pause() { port.call<Unit, Unit>(PAUSE, Unit) }
    override suspend fun start() { port.call<Unit, Unit>(START, Unit) }

    private companion object {
        val STATE = Address("task-list-screen", "timer-state")
        val SELECT = Address("task-list-screen", "timer-select")
        val PAUSE = Address("task-list-screen", "timer-pause")
        val START = Address("task-list-screen", "timer-start")
    }
}
