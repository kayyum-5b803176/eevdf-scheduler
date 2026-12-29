package com.eevdf.kernel.network

import com.eevdf.kernel.eventbus.BusLog
import com.eevdf.kernel.eventbus.PacketResult
import com.eevdf.kernel.supervisor.Supervisor
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Each packet leaves one row in the log with the packet as data (7.47.0), so a screen needs no text parsing. */
class PacketRecordTest {

    private val mode = Address("storage", "call-switch", "mode")
    private val sender = Node("autoswitch", "calls", "Handler")
    private val log = BusLog()
    private val net = CoreRouter(Supervisor(), log)

    private fun packet() = log.events.value.first().packet!!

    @Test
    fun `an answered packet is recorded as OK with where it went and every hop`() = runBlocking<Unit> {
        net.serve(mode, "mode-handler.kt", EndpointHandler<Fields, Boolean> { f -> f.string("task"); true })
        net.port(sender).call<Fields, Boolean>(mode, Fields.of("task" to "Tea", "secs" to 5))
        val p = packet()
        assertEquals(PacketResult.OK, p.result)
        assertEquals("storage.mode", p.address)
        assertEquals("call-switch", p.toFolder)
        assertEquals("mode", p.endpoint)
        assertEquals("autoswitch", p.fromService)
        assertEquals("storage", p.toService)
        assertEquals("autoswitch/calls/Handler", p.fromNode)
        assertFalse(p.local)
        assertTrue(p.request, p.request.contains("task=Tea"))
        assertEquals("true  (ignored fields: secs)", p.reply)
        assertNull(p.problemHop)
        assertEquals(
            listOf("autoswitch/calls/calls-switch.kt", "autoswitch/manifest.kt", "core", "storage/manifest.kt", "storage/call-switch/call-switch-switch.kt", "storage/call-switch/mode-handler.kt"),
            p.hops.map { it.name },
        )
        assertTrue(p.hops.all { it.state == "PASSED" })
        assertTrue(p.elapsedMillis >= 0)
    }

    @Test
    fun `each hop records what it is and how long after sending the packet reached it`() = runBlocking<Unit> {
        net.serve(mode, "mode-handler.kt", EndpointHandler<Fields, Boolean> { true })
        net.port(sender).call<Fields, Boolean>(mode, Fields.of("task" to "Tea"))
        val hops = packet().hops
        assertEquals(listOf("SWITCH", "ROUTER", "CORE", "ROUTER", "SWITCH", "NODE"), hops.map { it.kind })
        assertTrue(hops.all { it.atMicros >= 0 && it.heldMicros >= 0 })
        assertEquals(hops.map { it.atMicros }, hops.map { it.atMicros }.sorted())
    }

    @Test
    fun `the node hop holds the packet for as long as its code runs`() = runBlocking<Unit> {
        net.serve(mode, "mode-handler.kt", EndpointHandler<Fields, Boolean> { delay(60); true })
        net.port(sender).call<Fields, Boolean>(mode, Fields.of("task" to "Tea"))
        val hops = packet().hops
        assertTrue(hops.last().heldMicros >= 50_000)
        assertTrue(hops.dropLast(1).all { it.heldMicros < 50_000 })
    }

    @Test
    fun `a packet inside one capability is recorded as local`() = runBlocking<Unit> {
        net.serve(Address("storage", "ring", "stop"), EndpointHandler<Unit, Unit> { })
        net.port(Node("storage", "schedule", "a.kt")).call<Unit, Unit>(Address("storage", "ring", "stop"), Unit)
        assertTrue(packet().local)
        assertEquals("storage", packet().fromService)
        assertEquals("storage", packet().toService)
    }

    @Test
    fun `each kind of ending has its own result and names the hop that stopped it`() = runBlocking<Unit> {
        net.serve(mode, EndpointHandler<Unit, Boolean> { delay(2_000); true })
        net.port(sender).call<Unit, Boolean>(mode, Unit, 40)
        assertEquals(PacketResult.NO_ANSWER, packet().result)
        assertEquals("storage/call-switch/mode", packet().problemHop)

        net.port(sender).call<Unit, Boolean>(Address("storage", "call-switch", "other"), Unit)
        assertEquals(PacketResult.UNRECOGNIZED, packet().result)
        assertEquals("storage/call-switch/call-switch-switch.kt", packet().problemHop)

        net.port(sender).call<Unit, Boolean>(Address("nowhere", "x"), Unit)
        assertEquals(PacketResult.NO_ROUTE, packet().result)
        assertEquals("core", packet().problemHop)
    }

    @Test
    fun `a failed packet and a denied packet are recorded as such`() = runBlocking<Unit> {
        net.serve(mode, EndpointHandler<Unit, Boolean> { error("disk full") })
        net.port(sender).call<Unit, Boolean>(mode, Unit)
        assertEquals(PacketResult.FAILED, packet().result)
        assertTrue(packet().reply, packet().reply.contains("disk full"))

        val strict = BusLog()
        val rules = AccessRules.fromManifests(emptyList())
        val locked = CoreRouter(Supervisor(), strict, rules)
        locked.port(sender).call<Unit, Boolean>(mode, Unit)
        assertEquals(PacketResult.DENIED, strict.events.value.first().packet!!.result)
    }

    @Test
    fun `a packet leaves one row and a plain bus event has no packet`() = runBlocking<Unit> {
        net.serve(mode, EndpointHandler<Unit, Boolean> { true })
        net.port(sender).call<Unit, Boolean>(mode, Unit)
        log.record("some.topic", "someone", "hello")
        assertEquals(2, log.events.value.size)
        assertNull(log.events.value.first().packet)
        assertEquals("net:storage.mode", log.events.value.last().topicName)
    }
}
