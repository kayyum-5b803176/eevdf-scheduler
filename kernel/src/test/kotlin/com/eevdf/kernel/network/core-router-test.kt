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
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** The packet network: a packet passes the sender's switch, the sender's router, the core, the destination router and switch. */
class CoreRouterTest {

    private val mode = Address("storage", "call-switch", "mode")
    private val sender = Node("autoswitch", "calls", "Handler")
    private val supervisor = Supervisor()
    private val log = BusEventLog()

    private fun router(rules: AccessRules = AccessRules.OPEN) = CoreRouter(supervisor, log, rules)

    private fun manifest(
        id: String, calls: Set<Address> = emptySet(), serves: Set<Address> = emptySet(),
        switchCalls: Map<String, Set<Address>> = emptyMap(),
    ) = object : CapabilityManifest {
        override val capabilityId = id
        override val publishes: Set<Topic<*>> = emptySet()
        override val subscribes: Set<Topic<*>> = emptySet()
        override val calls = calls
        override val serves = serves
        override val switchCalls = switchCalls
        override fun fallbackWhenUnavailable(topic: Topic<*>) {}
    }

    private fun lastNote() = log.events.value.first().payload

    private suspend fun CoreRouter.ask(to: Address = mode, from: Node = sender, timeoutMillis: Long = 5_000): Reply<Boolean> =
        port(from).call(to, Unit, timeoutMillis)

    @Test
    fun `a call reaches the endpoint by address and returns its answer`() = runBlocking {
        val net = router()
        net.serve(mode, EndpointHandler<Unit, Boolean> { true })
        assertEquals(Reply.Ok(true), net.ask())
        assertTrue(lastNote().startsWith("← true"))
    }

    @Test
    fun `a packet passes five hops and the endpoint in order and each hop counts it`() = runBlocking {
        val net = router()
        net.serve(mode, EndpointHandler<Unit, Boolean> { true })
        val reply = net.ask()
        assertEquals(
            listOf(
                "switch:autoswitch/calls", "router:autoswitch", "core", "router:storage",
                "switch:storage/call-switch", "endpoint:storage/call-switch/mode",
            ),
            reply.trace.hops.map { it.name },
        )
        assertTrue(reply.trace.hops.all { it.state == HopState.PASSED })
        assertEquals(null, reply.trace.lostAt)
        assertTrue(lastNote().contains("packet #1  all 6 hops passed"))
        val levels = net.levels().associate { it.name to it.received }
        for (hop in listOf("core", "router:autoswitch", "router:storage", "switch:autoswitch/calls", "switch:storage/call-switch")) {
            assertEquals("hop $hop", 1L, levels[hop])
        }
    }

    @Test
    fun `each packet gets its own id`() = runBlocking {
        val net = router()
        net.serve(mode, EndpointHandler<Unit, Boolean> { true })
        assertEquals(1L, net.ask().trace.packetId)
        assertEquals(2L, net.ask().trace.packetId)
    }

    @Test
    fun `no service is NoRoute at the core, an unknown switch at the router, an unknown endpoint at the switch`() = runBlocking {
        val net = router()
        assertEquals(Reply.NoRoute("core"), net.ask())
        net.serve(mode, EndpointHandler<Unit, Boolean> { true })
        assertEquals(Reply.NoRoute("router:storage"), net.ask(Address("storage", "elsewhere", "mode")))
        assertEquals(Reply.NoRoute("switch:storage/call-switch"), net.ask(Address("storage", "call-switch", "other")))
    }

    @Test
    fun `an endpoint that throws gives Failed with its message and is logged as failed`() = runBlocking {
        val net = router()
        net.serve(mode, EndpointHandler<Unit, Boolean> { error("disk full") })
        assertEquals(Reply.Failed("disk full"), net.ask())
        assertTrue(lastNote().startsWith("← (failed: disk full)"))
        assertEquals(1L, net.stats().single().failed)
    }

    @Test
    fun `an endpoint slower than the timeout gives TimedOut`() = runBlocking {
        val net = router()
        net.serve(mode, EndpointHandler<Unit, Boolean> { delay(2_000); true })
        val reply = net.ask(timeoutMillis = 50)
        assertEquals(Reply.TimedOut(50), reply)
        assertTrue(lastNote().startsWith("← (timed out"))
    }

    @Test
    fun `a packet that never comes back is lost at the last hop it entered, not at an earlier one`() = runBlocking {
        val net = router()
        net.serve(mode, EndpointHandler<Unit, Boolean> { delay(2_000); true })
        val reply = net.ask(timeoutMillis = 50)
        assertEquals("endpoint:storage/call-switch/mode", reply.trace.lostAt)
        assertEquals(6, reply.trace.hops.size)
        assertTrue(reply.trace.hops.dropLast(1).all { it.state == HopState.PASSED })
        val note = lastNote()
        assertTrue(note, note.contains("  ● endpoint:storage/call-switch/mode  LOST"))
        assertTrue(note, note.contains("  ✓ core"))
        assertEquals(1L, net.stats().single().lost)
        assertEquals(0L, net.stats().single().failed)
    }

    @Test
    fun `a hop that refuses the packet is marked stopped and is not lost`() = runBlocking {
        val net = router()
        val reply = net.ask()
        assertEquals(Reply.NoRoute("core"), reply)
        assertEquals(null, reply.trace.lostAt)
        assertEquals(HopState.STOPPED, reply.trace.stoppedAt?.state)
        assertEquals("core", reply.trace.stoppedAt?.name)
        assertTrue(lastNote().contains("  ✗ core  STOPPED"))
    }

    @Test
    fun `an endpoint that throws is marked failed, not lost`() = runBlocking {
        val net = router()
        net.serve(mode, EndpointHandler<Unit, Boolean> { error("x") })
        val reply = net.ask()
        assertEquals(null, reply.trace.lostAt)
        assertEquals(HopState.FAILED, reply.trace.stoppedAt?.state)
        assertTrue(lastNote().contains("FAILED"))
    }

    @Test
    fun `a quarantined service is Unavailable at its router`() = runBlocking {
        val net = router()
        net.serve(mode, EndpointHandler<Unit, Boolean> { true })
        repeat(3) { supervisor.recordHang("storage") }
        assertEquals(Reply.Unavailable("router:storage"), net.ask())
    }

    @Test
    fun `the sender's switch refuses an address its folder does not declare, before the router sees it`() = runBlocking {
        val rules = AccessRules.fromManifests(listOf(
            manifest("storage", serves = setOf(mode)),
            manifest("autoswitch", calls = setOf(mode), switchCalls = mapOf("other-folder" to setOf(mode))),
        ))
        val net = router(rules)
        net.serve(mode, EndpointHandler<Unit, Boolean> { true })
        assertEquals(Reply.Denied("switch:autoswitch/calls"), net.ask())
        val levels = net.levels().associate { it.name to it }
        assertEquals(1L, levels.getValue("switch:autoswitch/calls").dropped)
        assertEquals(null, levels["core"]?.received?.takeIf { it > 0 })
    }

    @Test
    fun `the sender's router refuses an address the capability does not declare, after its switch let it out`() = runBlocking {
        val rules = AccessRules.fromManifests(listOf(
            manifest("storage", serves = setOf(mode)),
            manifest("autoswitch", switchCalls = mapOf("calls" to setOf(mode))),
        ))
        val net = router(rules)
        net.serve(mode, EndpointHandler<Unit, Boolean> { true })
        assertEquals(Reply.Denied("router:autoswitch"), net.ask())
        assertTrue(lastNote().contains("denied by router:autoswitch"))
    }

    @Test
    fun `a declared sender gets through, an unknown sender and an undeclared service are refused`() = runBlocking {
        val rules = AccessRules.fromManifests(listOf(
            manifest("storage", serves = setOf(mode)),
            manifest("autoswitch", calls = setOf(mode), switchCalls = mapOf("calls" to setOf(mode))),
        ))
        val net = router(rules)
        net.serve(mode, EndpointHandler<Unit, Boolean> { true })
        assertEquals(Reply.Ok(true), net.ask())
        assertEquals(Reply.Denied("switch:stranger/x"), net.ask(from = Node("stranger", "x", "F")))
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
        net.port(sender).post(mode, "hello")
        assertEquals("hello", withTimeout(2_000) { ran.await() })
    }

    @Test
    fun `endpoint stats and the log show the request then the ending`() = runBlocking {
        val net = router()
        net.serve(mode, EndpointHandler<Unit, Boolean> { true })
        net.ask(); net.ask()
        assertEquals(listOf(RouteStats("storage/call-switch/mode", 2, 0)), net.stats())
        assertEquals(listOf("storage/call-switch/mode"), net.addresses())
        assertEquals(setOf("net:storage/call-switch/mode"), log.events.value.map { it.topicName }.toSet())
        assertEquals(4, log.events.value.size)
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
