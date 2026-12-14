package com.eevdf.kernel.network

import com.eevdf.kernel.eventbus.BusEventLog
import com.eevdf.kernel.eventbus.CapabilityManifest
import com.eevdf.kernel.eventbus.Topic
import com.eevdf.kernel.supervisor.Supervisor
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** The packet network's core: routing by address, every way a call can end, the access rules and the counters. */
class CoreRouterTest {

    private val mode = Address("storage", "call-switch", "mode")
    private val supervisor = Supervisor()
    private val log = BusEventLog()

    private fun router(rules: AccessRules = AccessRules.OPEN) = CoreRouter(supervisor, log, rules)

    private fun manifest(id: String, calls: Set<Address> = emptySet(), serves: Set<Address> = emptySet()) = object : CapabilityManifest {
        override val capabilityId = id
        override val publishes: Set<Topic<*>> = emptySet()
        override val subscribes: Set<Topic<*>> = emptySet()
        override val calls = calls
        override val serves = serves
        override fun fallbackWhenUnavailable(topic: Topic<*>) {}
    }

    private fun lastNote() = log.events.value.first().payload

    @Test
    fun `a call reaches the endpoint by address and returns its answer`() = runBlocking {
        val net = router()
        net.serve(mode, EndpointHandler<Unit, Boolean> { true })
        val reply: Reply<Boolean> = net.call(mode, Unit, "caller")
        assertEquals(Reply.Ok(true), reply)
        assertEquals("← true", lastNote())
    }

    @Test
    fun `no service, or no endpoint in a service, is NoRoute`() = runBlocking {
        val net = router()
        assertEquals(Reply.NoRoute, net.call<Unit, Boolean>(mode, Unit, "caller"))
        net.serve(mode, EndpointHandler<Unit, Boolean> { true })
        assertEquals(Reply.NoRoute, net.call<Unit, Boolean>(Address("storage", "call-switch", "other"), Unit, "caller"))
        assertEquals(Reply.NoRoute, net.call<Unit, Boolean>(Address("storage", "elsewhere", "mode"), Unit, "caller"))
    }

    @Test
    fun `an endpoint that throws gives Failed with its message and is logged as failed`() = runBlocking {
        val net = router()
        net.serve(mode, EndpointHandler<Unit, Boolean> { error("disk full") })
        assertEquals(Reply.Failed("disk full"), net.call<Unit, Boolean>(mode, Unit, "caller"))
        assertEquals("← (failed: disk full)", lastNote())
        assertEquals(1L, net.stats().single().failed)
    }

    @Test
    fun `an endpoint slower than the timeout gives TimedOut`() = runBlocking {
        val net = router()
        net.serve(mode, EndpointHandler<Unit, Boolean> { delay(2_000); true })
        assertEquals(Reply.TimedOut, net.call<Unit, Boolean>(mode, Unit, "caller", timeoutMillis = 50))
        assertTrue(lastNote().startsWith("← (timed out"))
    }

    @Test
    fun `a quarantined service is Unavailable`() = runBlocking {
        val net = router()
        net.serve(mode, EndpointHandler<Unit, Boolean> { true })
        repeat(3) { supervisor.recordHang("storage") }
        assertEquals(Reply.Unavailable, net.call<Unit, Boolean>(mode, Unit, "caller"))
    }

    @Test
    fun `the rules deny a sender that does not declare the address, and refuse a service that does not declare it`() = runBlocking {
        val rules = AccessRules.fromManifests(listOf(
            manifest("storage", serves = setOf(mode)),
            manifest("autoswitch", calls = setOf(mode)),
            manifest("stranger"),
        ))
        val net = router(rules)
        net.serve(mode, EndpointHandler<Unit, Boolean> { true })
        assertEquals(Reply.Ok(true), net.call<Unit, Boolean>(mode, Unit, "autoswitch"))
        assertEquals(Reply.Denied, net.call<Unit, Boolean>(mode, Unit, "stranger"))
        assertEquals(Reply.Denied, net.call<Unit, Boolean>(mode, Unit, "unknown-sender"))
        try {
            net.serve(Address("autoswitch", "x", "y"), EndpointHandler<Unit, Unit> { })
            fail("a service may serve only what its manifest declares")
        } catch (e: IllegalStateException) { /* expected */ }
    }

    @Test
    fun `an endpoint has exactly one handler`() {
        val net = router()
        net.serve(mode, EndpointHandler<Unit, Boolean> { true })
        try {
            net.serve(mode, EndpointHandler<Unit, Boolean> { false })
            fail("a second handler for one address must fail")
        } catch (e: IllegalStateException) { /* expected */ }
    }

    @Test
    fun `post does not wait, and the endpoint still runs`() = runBlocking {
        val net = router()
        val ran = CompletableDeferred<String>()
        net.serve(mode, EndpointHandler<String, Unit> { ran.complete(it) })
        net.post(mode, "hello", "caller")
        assertEquals("hello", withTimeout(2_000) { ran.await() })
    }

    @Test
    fun `stats count each endpoint and the log shows the request then the ending`() = runBlocking {
        val net = router()
        net.serve(mode, EndpointHandler<Unit, Boolean> { true })
        net.call<Unit, Boolean>(mode, Unit, "caller")
        net.call<Unit, Boolean>(mode, Unit, "caller")
        assertEquals(listOf(RouteStats("storage/call-switch/mode", 2, 0)), net.stats())
        assertEquals(listOf("storage/call-switch/mode"), net.addresses())
        val topics = log.events.value.map { it.topicName }.toSet()
        assertEquals(setOf("net:storage/call-switch/mode"), topics)
        assertEquals(4, log.events.value.size)
        assertFalse(log.events.value.any { it.publisherId.isEmpty() })
    }

    @Test
    fun `the bus lists the manifests' addresses so the Rules tab can show them`() {
        val bus = com.eevdf.kernel.eventbus.EventBus(supervisor, log)
        bus.declare(listOf(manifest("storage", serves = setOf(mode)), manifest("autoswitch", calls = setOf(mode))))
        val route = bus.declared().single { it.topicName == "net:storage/call-switch/mode" }
        assertEquals(listOf("autoswitch"), route.senders)
        assertEquals(listOf("storage"), route.receivers)
        assertTrue(route.isRequest)
    }
}
