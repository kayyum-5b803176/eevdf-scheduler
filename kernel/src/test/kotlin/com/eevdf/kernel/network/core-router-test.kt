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
        joins: Set<Address> = emptySet(), critical: Set<Address> = emptySet(),
    ) = object : CapabilityManifest {
        override val capabilityId = id
        override val publishes: Set<Topic<*>> = emptySet()
        override val subscribes: Set<Topic<*>> = emptySet()
        override val calls = calls
        override val serves = serves
        override val switchCalls = switchCalls
        override val joins = joins
        override val critical = critical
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
        assertTrue(lastNote().contains("← true"))
    }

    @Test
    fun `a packet passes five hops and the endpoint in order and each hop counts it`() = runBlocking {
        val net = router()
        net.serve(mode, EndpointHandler<Unit, Boolean> { true })
        val reply = net.ask()
        assertEquals(
            listOf(
                "autoswitch/calls/calls-switch.kt", "autoswitch/manifest.kt", "core", "storage/manifest.kt",
                "storage/call-switch/call-switch-switch.kt", "storage/call-switch/mode",
            ),
            reply.trace.hops.map { it.name },
        )
        assertTrue(reply.trace.hops.all { it.state == HopState.PASSED })
        assertEquals(null, reply.trace.lostAt)
        assertTrue(lastNote().contains("packet #1  all 6 hops passed"))
        val levels = net.levels().associate { it.name to it.received }
        for (hop in listOf("core", "autoswitch/manifest.kt", "storage/manifest.kt", "autoswitch/calls/calls-switch.kt", "storage/call-switch/call-switch-switch.kt")) {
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
    fun `no service is NoRoute at the core, an unknown switch at the router, an unknown endpoint is Unrecognized at the switch`() = runBlocking {
        val net = router()
        assertEquals(Reply.NoRoute("core"), net.ask())
        net.serve(mode, EndpointHandler<Unit, Boolean> { true })
        assertEquals(Reply.NoRoute("storage/manifest.kt"), net.ask(Address("storage", "elsewhere", "mode")))
        assertEquals(Reply.Unrecognized("storage/call-switch/call-switch-switch.kt"), net.ask(Address("storage", "call-switch", "other")))
    }

    @Test
    fun `an endpoint that throws gives Failed with its message and is logged as failed`() = runBlocking {
        val net = router()
        net.serve(mode, EndpointHandler<Unit, Boolean> { error("disk full") })
        assertEquals(Reply.Failed("disk full"), net.ask())
        assertTrue(lastNote().contains("← (failed: disk full)"))
        assertEquals(1L, net.stats().single().failed)
    }

    @Test
    fun `an endpoint slower than the timeout gives TimedOut`() = runBlocking {
        val net = router()
        net.serve(mode, EndpointHandler<Unit, Boolean> { delay(2_000); true })
        val reply = net.ask(timeoutMillis = 50)
        assertEquals(Reply.TimedOut(50), reply)
        assertTrue(lastNote().contains("← (timed out"))
    }

    @Test
    fun `a packet that never comes back is lost at the last hop it entered, not at an earlier one`() = runBlocking {
        val net = router()
        net.serve(mode, EndpointHandler<Unit, Boolean> { delay(2_000); true })
        val reply = net.ask(timeoutMillis = 50)
        assertEquals("storage/call-switch/mode", reply.trace.lostAt)
        assertEquals(6, reply.trace.hops.size)
        assertTrue(reply.trace.hops.dropLast(1).all { it.state == HopState.PASSED })
        val note = lastNote()
        assertTrue(note, note.contains("  ● storage/call-switch/mode  LOST"))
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
        assertEquals(Reply.Unavailable("storage/manifest.kt"), net.ask())
    }

    @Test
    fun `the sender's switch refuses an address its folder does not declare, before the router sees it`() = runBlocking {
        val rules = AccessRules.fromManifests(listOf(
            manifest("storage", serves = setOf(mode)),
            manifest("autoswitch", calls = setOf(mode), switchCalls = mapOf("other-folder" to setOf(mode))),
        ))
        val net = router(rules)
        net.serve(mode, EndpointHandler<Unit, Boolean> { true })
        assertEquals(Reply.Denied("autoswitch/calls/calls-switch.kt"), net.ask())
        val levels = net.levels().associate { it.name to it }
        assertEquals(1L, levels.getValue("autoswitch/calls/calls-switch.kt").dropped)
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
        assertEquals(Reply.Denied("autoswitch/manifest.kt"), net.ask())
        assertTrue(lastNote().contains("denied by autoswitch/manifest.kt"))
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
        assertEquals(Reply.Denied("stranger/x/x-switch.kt"), net.ask(from = Node("stranger", "x", "F")))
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
        val receipt = net.port(sender).post(mode, "hello")
        assertEquals("hello", withTimeout(2_000) { ran.await() })
        assertEquals(Reply.Ok(Unit), withTimeout(2_000) { receipt.await() })
        assertTrue(receipt.accepted && receipt.delivered && receipt.done)
        assertEquals(1L, receipt.trace.packetId)
    }

    @Test
    fun `endpoint stats count each packet and the log holds one row per packet with its request and its ending`() = runBlocking {
        val net = router()
        net.serve(mode, EndpointHandler<Unit, Boolean> { true })
        net.ask(); net.ask()
        assertEquals(listOf(RouteStats("storage/call-switch/mode", 2, 0)), net.stats())
        assertEquals(listOf("storage/call-switch/mode"), net.addresses())
        assertEquals(setOf("net:storage/call-switch/mode"), log.events.value.map { it.topicName }.toSet())
        assertEquals(2, log.events.value.size)
        assertTrue(log.events.value.all { it.payload.startsWith("→ ") && it.payload.contains("\n← ") })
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

    // ── 7.35.0: critical addresses, receipts, groups ────────────────────────

    @Test
    fun `a critical address is tried even while its service is quarantined, a normal one is not`() = runBlocking {
        val other = Address("storage", "call-switch", "other")
        val rules = AccessRules.fromManifests(listOf(
            manifest("storage", serves = setOf(mode, other), critical = setOf(mode)),
            manifest("autoswitch", calls = setOf(mode, other), switchCalls = mapOf("calls" to setOf(mode, other))),
        ))
        val net = router(rules)
        net.serve(mode, EndpointHandler<Unit, Boolean> { true })
        net.serve(other, EndpointHandler<Unit, Boolean> { true })
        repeat(3) { supervisor.recordHang("storage") }
        assertEquals(Reply.Unavailable("storage/manifest.kt"), net.ask(other))   // asked first: a success would clear the quarantine
        assertEquals(Reply.Ok(true), net.ask(mode))
    }

    private val ringing = Address("group", "alarm", "ringing")
    private val soundCue = Address("sound", "cue", "ring")
    private val vibrationCue = Address("vibration", "cue", "ring")
    private val alarm = Node("alarm-ringer", "ring", "Expiry")

    private fun groupRules(sendFromFolder: Boolean = true, joinSound: Boolean = true) = AccessRules.fromManifests(listOf(
        manifest("alarm-ringer", calls = setOf(ringing), switchCalls = if (sendFromFolder) mapOf("ring" to setOf(ringing)) else emptyMap()),
        manifest("sound", serves = setOf(soundCue), joins = if (joinSound) setOf(ringing) else emptySet()),
        manifest("vibration", serves = setOf(vibrationCue), joins = setOf(ringing)),
    ))

    @Test
    fun `a group send reports each member separately, so one lost receiver does not hide behind the others`() = runBlocking {
        val net = router(groupRules())
        net.serve(soundCue, EndpointHandler<String, Unit> { delay(2_000) })        // never answers in time
        net.serve(vibrationCue, EndpointHandler<String, Unit> { })
        net.join(ringing, soundCue)
        net.join(ringing, vibrationCue)

        val result = net.port(alarm).broadcast(ringing, "task", timeoutMillis = 50)
        assertEquals(2, result.deliveries.size)
        assertEquals(listOf(vibrationCue), result.handled.map { it.member })
        assertEquals(listOf(soundCue), result.missed.map { it.member })
        assertEquals("sound/cue/ring", result.missed.single().reply.trace.lostAt)
        assertEquals(null, result.handled.single().reply.trace.lostAt)
        assertEquals(false, result.allHandled)
        // each member's trace shares the sender's first hops
        val hops = result.handled.single().reply.trace.hops.map { it.name }
        assertEquals(listOf("alarm-ringer/ring/ring-switch.kt", "alarm-ringer/manifest.kt", "core", "vibration/manifest.kt"), hops.take(4))
        assertTrue(log.events.value.any { it.payload.startsWith("← handled by 1 of 2") })
    }

    @Test
    fun `a group send refused by the sender's folder reaches nobody and says which hop refused it`() = runBlocking {
        val net = router(groupRules(sendFromFolder = false))
        var ran = false
        net.serve(soundCue, EndpointHandler<String, Unit> { ran = true })
        net.join(ringing, soundCue)
        val result = net.port(alarm).broadcast(ringing, "task")
        assertEquals(Reply.Denied("alarm-ringer/ring/ring-switch.kt"), result.refused)
        assertTrue(result.deliveries.isEmpty())
        assertEquals(false, result.allHandled)
        assertEquals(false, ran)
    }

    @Test
    fun `a service may join only the groups its manifest lists, and only with an endpoint it serves`() {
        val net = router(groupRules(joinSound = false))
        net.serve(soundCue, EndpointHandler<String, Unit> { })
        try { net.join(ringing, soundCue); fail("sound does not declare the group in joins") } catch (e: IllegalStateException) { /* expected */ }
        try { net.join(ringing, vibrationCue); fail("an endpoint that is not served cannot join") } catch (e: IllegalStateException) { /* expected */ }
        try { net.join(soundCue, soundCue); fail("only a group address can be joined") } catch (e: IllegalStateException) { /* expected */ }
    }

    @Test
    fun `a retained group keeps its last value and hands it to a member that joins later`() = runBlocking {
        val net = router(groupRules())
        net.serve(soundCue, EndpointHandler<String, Unit> { })
        net.join(ringing, soundCue)
        net.port(alarm).broadcast(ringing, "task-1", retained = true)
        net.port(alarm).broadcast(ringing, "task-2", retained = true)
        assertEquals("task-2", net.lastValue(ringing))

        val got = CompletableDeferred<String>()
        net.serve(vibrationCue, EndpointHandler<String, Unit> { got.complete(it) })
        net.join(ringing, vibrationCue)
        assertEquals("task-2", withTimeout(2_000) { got.await() })
    }

    @Test
    fun `a group with no members is trivially handled and a non-retained send keeps nothing`() = runBlocking {
        val net = router(groupRules())
        val result = net.port(alarm).broadcast(ringing, "x")
        assertTrue(result.allHandled)
        assertEquals(null, net.lastValue(ringing))
    }

    @Test
    fun `a flat sender and a flat destination pass only the two manifest files and the core, and the endpoint is named by its file`() = runBlocking {
        val net = router()
        val flat = Address("alarm-ringer", "schedule-start")
        net.serve(flat, "alarm-command-handler.kt", EndpointHandler<Unit, Boolean> { true })
        val reply = net.port(Node("task-list-screen", "alarm-line.kt")).call<Unit, Boolean>(flat, Unit)
        assertEquals(Reply.Ok(true), reply)
        assertEquals(
            listOf("task-list-screen/manifest.kt", "core", "alarm-ringer/manifest.kt", "alarm-ringer/alarm-command-handler.kt"),
            reply.trace.hops.map { it.name },
        )
        assertEquals("alarm-ringer/schedule-start", flat.toString())
        assertTrue(log.events.value.any { it.payload.contains("[from task-list-screen/alarm-line.kt,") })
    }

    @Test
    fun `a sender in a real sub-folder leaves by that folder's switch file first, and a destination in one is entered through its switch file`() = runBlocking {
        val net = router()
        val inFolder = Address("multi-device-sync", "logic", "should-ring")
        net.serve(inFolder, "alarm-sync.kt", EndpointHandler<Unit, Boolean> { true })
        val reply = net.port(Node("alarm-ringer", "ring", "alarm-expiry.kt")).call<Unit, Boolean>(inFolder, Unit)
        assertEquals(
            listOf(
                "alarm-ringer/ring/ring-switch.kt", "alarm-ringer/manifest.kt", "core",
                "multi-device-sync/manifest.kt", "multi-device-sync/logic/logic-switch.kt", "multi-device-sync/logic/alarm-sync.kt",
            ),
            reply.trace.hops.map { it.name },
        )
    }

    @Test
    fun `a flat destination with nothing at that name stops at its manifest file`() = runBlocking {
        val net = router()
        net.serve(Address("alarm-ringer", "ring-stop"), EndpointHandler<Unit, Boolean> { true })
        val reply = net.port(Node("a", "f.kt")).call<Unit, Boolean>(Address("alarm-ringer", "nothing"), Unit)
        assertEquals(Reply.Unrecognized("alarm-ringer/manifest.kt"), reply)
    }

    @Test
    fun `a packet between two folders of one capability goes switch to switch with no router and no core`() = runBlocking {
        val net = router()
        val stop = Address("alarm-ringer", "ring", "stop")
        net.serve(stop, "alarm-stop-receiver.kt", EndpointHandler<Unit, Boolean> { true })
        val reply = net.port(Node("alarm-ringer", "schedule", "alarm-scheduler.kt")).call<Unit, Boolean>(stop, Unit)
        assertEquals(Reply.Ok(true), reply)
        assertEquals(
            listOf("alarm-ringer/schedule/schedule-switch.kt", "alarm-ringer/ring/ring-switch.kt", "alarm-ringer/ring/alarm-stop-receiver.kt"),
            reply.trace.hops.map { it.name },
        )
        assertTrue(log.events.value.any { it.payload.contains("[from alarm-ringer/schedule/alarm-scheduler.kt,") && it.payload.contains(", local]") })
        assertEquals(0L, net.levels().first { it.name == "core" }.received)
        assertEquals(0L, net.levels().first { it.name == "alarm-ringer/manifest.kt" }.received)
    }

    @Test
    fun `a top folder file reaches a sub-folder by its switch and a sub-folder file reaches the top folder straight`() = runBlocking {
        val net = router()
        val down = Address("alarm-ringer", "schedule", "set")
        val up = Address("alarm-ringer", "start")
        net.serve(down, "alarm-scheduler.kt", EndpointHandler<Unit, Boolean> { true })
        net.serve(up, "alarm-command-handler.kt", EndpointHandler<Unit, Boolean> { true })
        val fromTop = net.port(Node("alarm-ringer", "alarm-command-handler.kt")).call<Unit, Boolean>(down, Unit)
        assertEquals(listOf("alarm-ringer/schedule/schedule-switch.kt", "alarm-ringer/schedule/alarm-scheduler.kt"), fromTop.trace.hops.map { it.name })
        val fromFolder = net.port(Node("alarm-ringer", "ring", "alarm-expiry.kt")).call<Unit, Boolean>(up, Unit)
        assertEquals(listOf("alarm-ringer/ring/ring-switch.kt", "alarm-ringer/alarm-command-handler.kt"), fromFolder.trace.hops.map { it.name })
    }

    @Test
    fun `inside one capability the sender's switch still applies its rule, but the manifest calls list and quarantine do not`() = runBlocking {
        val stop = Address("alarm-ringer", "ring", "stop")
        val rules = AccessRules.fromManifests(listOf(
            manifest("alarm-ringer", serves = setOf(stop), switchCalls = mapOf("schedule" to setOf(stop))),
        ))
        val net = router(rules)
        net.serve(stop, "alarm-stop-receiver.kt", EndpointHandler<Unit, Boolean> { true })
        supervisor.recordHang("alarm-ringer")
        supervisor.recordHang("alarm-ringer")
        supervisor.recordHang("alarm-ringer")
        // schedule/ declares it (and the capability's calls is empty, the service is quarantined): still delivered.
        assertEquals(Reply.Ok(true), net.port(Node("alarm-ringer", "schedule", "alarm-scheduler.kt")).call<Unit, Boolean>(stop, Unit))
        // screen/ does not declare it: its own switch stops the packet.
        val denied = net.port(Node("alarm-ringer", "screen", "alarm-activity.kt")).call<Unit, Boolean>(stop, Unit)
        assertEquals(Reply.Denied("alarm-ringer/screen/screen-switch.kt"), denied)
    }

    @Test
    fun `a local packet to a missing endpoint stops at the destination switch, and a local post is accepted at once`() = runBlocking {
        val net = router()
        net.serve(Address("alarm-ringer", "ring", "stop"), "alarm-stop-receiver.kt", EndpointHandler<Unit, Boolean> { true })
        val missing = net.port(Node("alarm-ringer", "schedule", "alarm-scheduler.kt")).call<Unit, Boolean>(Address("alarm-ringer", "ring", "nothing"), Unit)
        assertEquals(Reply.Unrecognized("alarm-ringer/ring/ring-switch.kt"), missing)
        val receipt = net.port(Node("alarm-ringer", "schedule", "alarm-scheduler.kt")).post(Address("alarm-ringer", "ring", "stop"), Unit)
        assertEquals(Reply.Ok(true), receipt.await())
        assertTrue(receipt.accepted && receipt.delivered)
    }

    @Test
    fun `a packet that stays inside one folder passes that folder's switch once`() = runBlocking {
        val net = router()
        net.serve(Address("alarm-ringer", "ring", "stop"), "alarm-stop-receiver.kt", EndpointHandler<Unit, Boolean> { true })
        val reply = net.port(Node("alarm-ringer", "ring", "alarm-expiry.kt")).call<Unit, Boolean>(Address("alarm-ringer", "ring", "stop"), Unit)
        assertEquals(listOf("alarm-ringer/ring/ring-switch.kt", "alarm-ringer/ring/alarm-stop-receiver.kt"), reply.trace.hops.map { it.name })
    }
}
