package com.eevdf.kernel.network

import com.eevdf.kernel.eventbus.BusEventLog
import com.eevdf.kernel.supervisor.Supervisor
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** Flat packet payloads and the two replies that say a request was not understood (7.45.0). */
class FieldsTest {

    private val mode = Address("storage", "call-switch", "mode")
    private val sender = Node("autoswitch", "calls", "Handler")
    private val supervisor = Supervisor()
    private val log = BusEventLog()

    private fun network(): CoreRouter = CoreRouter(supervisor, log).also {
        it.serve(mode, "mode-handler.kt", EndpointHandler<Fields, Boolean> { f -> f.string("task"); f.long("secs"); true })
    }

    private suspend fun CoreRouter.send(to: Address, fields: Fields): Reply<Boolean> = port(sender).call(to, fields)

    private fun lastNote() = log.events.value.first().payload

    @Test
    fun `a packet that fits is answered and nothing is ignored`() = runBlocking<Unit> {
        val reply = network().send(mode, Fields.of("task" to "Tea", "secs" to 300))
        assertEquals(Reply.Ok(true), reply)
        assertFalse(lastNote().contains("ignored"))
    }

    @Test
    fun `fields the receiver never read are named in the log`() = runBlocking<Unit> {
        val reply = network().send(mode, Fields.of("task" to "Tea", "secs" to 300L, "colour" to "red", "loud" to true))
        assertEquals(Reply.Ok(true), reply)
        assertTrue(lastNote(), lastNote().contains("(ignored fields: colour, loud)"))
    }

    @Test
    fun `a request the service does not know is Unrecognized, dropped at its switch, and the log says what it does answer`() = runBlocking<Unit> {
        val net = network()
        val reply = net.send(Address("storage", "call-switch", "mode-v2"), Fields.of("task" to "Tea"))
        assertEquals(Reply.Unrecognized("storage/call-switch/call-switch-switch.kt"), reply)
        assertEquals("storage/call-switch/call-switch-switch.kt", reply.trace.stoppedAt?.name)
        assertTrue(lastNote(), lastNote().contains("(unrecognized: 'storage' does not know 'mode-v2'; it answers: mode)"))
        assertTrue(supervisor.isAvailable("storage"))
    }

    @Test
    fun `a missing field is Malformed, the service is not blamed and the endpoint counts it`() = runBlocking<Unit> {
        val net = network()
        repeat(12) { // far more than the failures that would quarantine a service
            assertEquals(Reply.Malformed("secs", "field 'secs' is missing"), net.send(mode, Fields.of("task" to "Tea")))
        }
        assertTrue(supervisor.isAvailable("storage"))
        assertTrue(lastNote().contains("(malformed: field 'secs' is missing)"))
        val row = net.stats().single()
        assertEquals(12L, row.malformed)
        assertEquals(0L, row.failed)
        assertEquals(Reply.Ok(true), net.send(mode, Fields.of("task" to "Tea", "secs" to 5)))
    }

    @Test
    fun `a field of the wrong type is Malformed and says which`() = runBlocking<Unit> {
        val reply = network().send(mode, Fields.of("task" to "Tea", "secs" to "soon"))
        assertTrue("$reply", reply is Reply.Malformed)
        assertEquals("secs", (reply as Reply.Malformed).field)
        assertTrue(reply.reason, reply.reason.contains("should be a whole number"))
    }

    @Test
    fun `a decimal is not a whole number`() {
        val f = Fields.of("n" to 1.5, "m" to 7)
        assertEquals(7L, f.long("m"))
        assertEquals(1.5, f.double("n"), 0.0)
        try { f.long("n"); fail("expected MalformedPacket") } catch (e: MalformedPacket) { assertEquals("n", e.field) }
    }

    @Test
    fun `an optional field falls back only when it is missing`() {
        val f = Fields.of("a" to "x", "b" to 3)
        assertEquals("x", f.stringOr("a", "d"))
        assertEquals("d", f.stringOr("missing", "d"))
        assertEquals(9L, f.longOr("missing", 9))
        assertTrue(f.booleanOr("missing", true))
        try { f.stringOr("b", "d"); fail("expected MalformedPacket") } catch (e: MalformedPacket) { assertEquals("b", e.field) }
        try { f.longOr("a", 1); fail("expected MalformedPacket") } catch (e: MalformedPacket) { assertEquals("a", e.field) }
    }

    @Test
    fun `a payload cannot carry an object`() {
        try { Fields.of("task" to listOf("Tea")); fail("expected IllegalArgumentException") } catch (_: IllegalArgumentException) { /* expected */ }
    }

    @Test
    fun `a handler that throws something else is still Failed and blamed`() = runBlocking<Unit> {
        val net = CoreRouter(supervisor, log).also { it.serve(mode, EndpointHandler<Fields, Boolean> { error("boom") }) }
        val reply = net.send(mode, Fields.EMPTY)
        assertEquals(Reply.Failed("boom"), reply)
        assertEquals(1L, net.stats().single().failed)
    }
}
