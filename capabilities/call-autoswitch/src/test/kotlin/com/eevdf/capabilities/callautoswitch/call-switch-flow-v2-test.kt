package com.eevdf.capabilities.callautoswitch

import com.eevdf.kernel.eventbus.BusLog
import com.eevdf.kernel.eventbus.EventBus
import com.eevdf.kernel.eventbus.TaskSelectRequest
import com.eevdf.kernel.eventbus.TimerStateSnapshot
import com.eevdf.kernel.network.Address
import com.eevdf.kernel.network.CoreRouter
import com.eevdf.kernel.network.EndpointHandler
import com.eevdf.kernel.network.Node
import com.eevdf.kernel.supervisor.Supervisor
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The call switch over bus v2 (7.70.0): the same flow, the timer owner reached by unicast. */
class CallSwitchFlowV2Test {

    private class Owner(net: CoreRouter, answers: Boolean = true) {
        val log = mutableListOf<String>()
        var current: String? = null
        var running = false
        val known = setOf("t1", "t2", "int-a")

        init {
            if (answers) {
                net.serve(Address("task-list-screen", "timer-state"), "owner.kt", EndpointHandler<Unit, TimerStateSnapshot> { _ ->
                    TimerStateSnapshot(taskId = current, taskName = current, running = running, interruptSlot = if (current == "int-a") "A" else null)
                })
                net.serve(Address("task-list-screen", "timer-select"), "owner.kt", EndpointHandler<TaskSelectRequest, Unit> { r ->
                    log += if (r.none) "select none" else "select ${r.interruptSlot ?: r.taskId}"
                    if (r.none) { running = false; current = null; return@EndpointHandler }
                    val id = if (r.interruptSlot == "A") "int-a" else r.taskId?.takeIf { it in known }
                    if (id != null) { running = false; current = id }
                })
                net.serve(Address("task-list-screen", "timer-start"), "owner.kt", EndpointHandler<Unit, Unit> { _ -> log += "start"; if (current != null) running = true })
                net.serve(Address("task-list-screen", "timer-pause"), "owner.kt", EndpointHandler<Unit, Unit> { _ -> log += "pause"; running = false })
            }
        }
    }

    private class Memory : CallReturnStore {
        var value = CallReturn(false, null, null, null, false)
        override fun begin(taskId: String?, symlinkId: String?, membershipId: String?, wasRunning: Boolean) { value = CallReturn(true, taskId, symlinkId, membershipId, wasRunning) }
        override fun load() = value
        override fun clear() { value = CallReturn(false, null, null, null, false) }
    }

    private class Rig(answers: Boolean = true, slot: String? = "A") {
        val net = CoreRouter(Supervisor(), BusLog())
        val owner = Owner(net, answers)
        val store = Memory()
        val flow = CallSwitchFlow(EventBus(Supervisor()), store, { slot }, { true }, timer = PortTimerOwner(net.port(Node("call-autoswitch", "call-switch-handler.kt"))))
    }

    @Test
    fun `a whole call over bus v2 selects, pauses and starts in order, and puts everything back`() = runBlocking<Unit> {
        val rig = Rig().apply { owner.current = "t2"; owner.running = true }
        rig.flow.onCallStarted()
        assertEquals(listOf("select A", "pause", "start"), rig.owner.log)
        assertEquals("int-a", rig.owner.current)
        assertTrue(rig.owner.running)
        rig.owner.log.clear()
        rig.flow.onCallEnded()
        assertEquals(listOf("pause", "select t2", "start"), rig.owner.log)
        assertEquals("t2", rig.owner.current)
        assertTrue(rig.owner.running)
        assertFalse(rig.store.value.active)
    }

    @Test
    fun `a paused task stays paused after the call`() = runBlocking<Unit> {
        val rig = Rig().apply { owner.current = "t1"; owner.running = false }
        rig.flow.onCallStarted(); rig.flow.onCallEnded()
        assertEquals("t1", rig.owner.current)
        assertFalse(rig.owner.running)
    }

    @Test
    fun `an owner that does not answer switches nothing and remembers nothing`() = runBlocking<Unit> {
        val rig = Rig(answers = false)
        rig.flow.onCallStarted()
        assertTrue(rig.owner.log.isEmpty())
        assertFalse(rig.store.value.active)
    }
}
