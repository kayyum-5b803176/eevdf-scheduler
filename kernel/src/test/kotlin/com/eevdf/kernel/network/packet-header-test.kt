package com.eevdf.kernel.network

import com.eevdf.kernel.eventbus.BusLog
import com.eevdf.kernel.eventbus.PacketResult
import com.eevdf.kernel.supervisor.Supervisor
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The header every packet carries, the fixed envelope, and the Incompatible reply (7.57.0). */
class PacketHeaderTest {

    private val ping = Address("music", "ping")
    private val sender = Node("autoswitch", "Handler")
    private val log = BusLog()

    @Test
    fun `the envelope is four bytes and never moves - marker E V then the version`() {
        assertArrayEquals(byteArrayOf(0x45, 0x56, 0x00, 0x02), Envelope.write(2))
        assertArrayEquals(byteArrayOf(0x45, 0x56, 0x01, 0x00), Envelope.write(256))
        assertEquals(Envelope.SIZE, Envelope.write(BUS_VERSION).size)
    }

    @Test
    fun `a version written is the version read, and a stranger is not a bus packet`() {
        for (v in listOf(1, 2, 3, 255, 256, 65535)) assertEquals(v, Envelope.readVersion(Envelope.write(v)))
        assertNull(Envelope.readVersion(byteArrayOf(0x45, 0x56, 0x00)))
        assertNull(Envelope.readVersion(byteArrayOf(0x00, 0x56, 0x00, 0x02)))
        assertNull(Envelope.readVersion(byteArrayOf(0x45, 0x56, 0x00, 0x00)))
    }

    @Test
    fun `a reader sees the version even when the rest of the packet is a newer layout it cannot parse`() {
        val future = Envelope.write(9) + byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8)
        assertEquals(9, Envelope.readVersion(future))
    }

    @Test
    fun `a packet in this build's version goes through and its header is recorded`() = runBlocking<Unit> {
        val net = CoreRouter(Supervisor(), log)
        net.serve(ping, "ping.kt", EndpointHandler<Fields, Boolean> { true })
        val reply = net.port(sender).call<Fields, Boolean>(ping, Fields.EMPTY, timeoutMillis = 1234)
        assertEquals(true, reply.orNull())
        val p = log.events.value.first().packet!!
        assertEquals(BUS_VERSION, p.busVersion)
        assertEquals(DEFAULT_HOPS_ALLOWED, p.hopsAllowed)
        assertEquals(1234L, p.deadlineMillis)
    }

    @Test
    fun `a packet in a version the receiver does not speak is answered Incompatible at the core and never delivered`() = runBlocking<Unit> {
        val net = CoreRouter(Supervisor(), log, speaks = setOf(3, 4))
        var reached = false
        net.serve(ping, "ping.kt", EndpointHandler<Fields, Boolean> { reached = true; true })
        val reply = net.port(sender, busVersion = 2).call<Fields, Boolean>(ping, Fields.EMPTY)
        assertTrue(reply.toString(), reply is Reply.Incompatible)
        assertEquals(listOf(3, 4), (reply as Reply.Incompatible).speaks)
        assertEquals(false, reached)
        val p = log.events.value.first().packet!!
        assertEquals(PacketResult.INCOMPATIBLE, p.result)
        assertEquals(2, p.busVersion)
        assertEquals(listOf(3, 4), p.peerSpeaks)
        assertEquals("core", p.problemHop)
    }

    @Test
    fun `a receiver that speaks two versions takes either`() = runBlocking<Unit> {
        val net = CoreRouter(Supervisor(), log, speaks = setOf(2, 3))
        net.serve(ping, "ping.kt", EndpointHandler<Fields, Boolean> { true })
        assertEquals(true, net.port(sender, busVersion = 2).call<Fields, Boolean>(ping, Fields.EMPTY).orNull())
        assertEquals(true, net.port(sender, busVersion = 3).call<Fields, Boolean>(ping, Fields.EMPTY).orNull())
    }

    @Test
    fun `an Incompatible reply does not count as a failure of the receiving service`() = runBlocking<Unit> {
        val supervisor = Supervisor()
        val net = CoreRouter(supervisor, log, speaks = setOf(3))
        net.serve(ping, "ping.kt", EndpointHandler<Fields, Boolean> { true })
        repeat(5) { net.port(sender, busVersion = 2).call<Fields, Boolean>(ping, Fields.EMPTY) }
        assertTrue(supervisor.isAvailable("music"))
    }
}
