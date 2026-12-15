package com.eevdf.kernel.network

import com.eevdf.kernel.eventbus.BusEventLog
import com.eevdf.kernel.eventbus.CapabilityManifest
import com.eevdf.kernel.eventbus.Topic
import com.eevdf.kernel.supervisor.Supervisor
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Admission control (7.44.0): a service's profile limits what runs at once, bounds what waits, and refuses the rest with `Busy`. */
class AdmissionTest {

    private val mode = Address("storage", "call-switch", "mode")
    private val sender = Node("autoswitch", "calls", "Handler")
    private val supervisor = Supervisor()
    private val log = BusEventLog()

    private fun manifest(
        id: String, profile: ResourceProfile = ResourceProfile(), calls: Set<Address> = emptySet(), serves: Set<Address> = emptySet(),
        switchCalls: Map<String, Set<Address>> = emptyMap(), critical: Set<Address> = emptySet(),
    ) = object : CapabilityManifest {
        override val capabilityId = id
        override val publishes: Set<Topic<*>> = emptySet()
        override val subscribes: Set<Topic<*>> = emptySet()
        override val profile = profile
        override val calls = calls
        override val serves = serves
        override val switchCalls = switchCalls
        override val critical = critical
        override fun fallbackWhenUnavailable(topic: Topic<*>) {}
    }

    /** A network where `storage` has [profile], serves [mode] with [handler], and `autoswitch` may call it. */
    private fun network(profile: ResourceProfile, critical: Set<Address> = emptySet(), handler: suspend () -> Boolean): CoreRouter {
        val rules = AccessRules.fromManifests(
            listOf(
                manifest("storage", profile, serves = setOf(mode), critical = critical),
                manifest("autoswitch", calls = setOf(mode), switchCalls = mapOf("calls" to setOf(mode))),
            ),
        )
        return CoreRouter(supervisor, log, rules).also { it.serve(mode, EndpointHandler<Unit, Boolean> { handler() }) }
    }

    private suspend fun CoreRouter.ask(timeoutMillis: Long = 5_000): Reply<Boolean> = port(sender).call(mode, Unit, timeoutMillis)

    @Test
    fun `a full lane answers Busy, the endpoint never sees it and the service is not blamed`() = runBlocking<Unit> {
        val release = CompletableDeferred<Unit>()
        var reached = 0
        val net = network(ResourceProfile(maxConcurrent = 1, queue = 1)) { reached++; release.await(); true }
        val running = async { net.ask() }
        yield()
        val waiting = async { net.ask() }
        yield()
        val refused = net.ask()
        assertTrue("$refused", refused is Reply.Busy)
        assertEquals("storage/call-switch/call-switch-switch.kt", (refused as Reply.Busy).at)
        assertEquals(1, reached)
        assertTrue(supervisor.isAvailable("storage"))
        assertEquals("storage/call-switch/call-switch-switch.kt", refused.trace.stoppedAt?.name)
        release.complete(Unit)
        assertEquals(listOf<Reply<Boolean>>(Reply.Ok(true), Reply.Ok(true)), awaitAll(running, waiting))
        assertEquals(2, reached)
    }

    @Test
    fun `a waiting packet runs as soon as a slot frees`() = runBlocking<Unit> {
        val release = CompletableDeferred<Unit>()
        val order = mutableListOf<String>()
        var n = 0
        val net = network(ResourceProfile(maxConcurrent = 1, queue = 4)) {
            val me = "run${++n}"
            order += "start $me"
            if (n == 1) release.await()
            order += "end $me"
            true
        }
        val first = async { net.ask() }
        yield()
        val second = async { net.ask() }
        yield()
        assertEquals(listOf("start run1"), order)
        release.complete(Unit)
        awaitAll(first, second)
        assertEquals(listOf("start run1", "end run1", "start run2", "end run2"), order)
    }

    @Test
    fun `a packet that waits its whole time gets Busy`() = runBlocking<Unit> {
        val release = CompletableDeferred<Unit>()
        val net = network(ResourceProfile(maxConcurrent = 1, queue = 4)) { release.await(); true }
        val running = async { net.ask() }
        yield()
        val late = net.ask(timeoutMillis = 60)
        assertTrue("$late", late is Reply.Busy)
        assertTrue(supervisor.isAvailable("storage"))
        release.complete(Unit)
        assertEquals(Reply.Ok(true), running.await())
        // The abandoned waiter left the lane: the next packet is not stuck behind it.
        assertEquals(Reply.Ok(true), net.ask())
    }

    @Test
    fun `a bulk service has a quarter of the lane`() = runBlocking<Unit> {
        val release = CompletableDeferred<Unit>()
        val net = network(ResourceProfile(priority = Priority.BULK, maxConcurrent = 1, queue = 8)) { release.await(); true }
        val held = (1..3).map { async { net.ask() }.also { yield() } } // one runs, two wait (8 / 4 = 2)
        val refused = net.ask()
        assertTrue("$refused", refused is Reply.Busy)
        release.complete(Unit)
        assertEquals(List(3) { Reply.Ok(true) }, awaitAll(*held.toTypedArray()))
    }

    @Test
    fun `a normal service queues the full lane`() = runBlocking<Unit> {
        val release = CompletableDeferred<Unit>()
        val net = network(ResourceProfile(maxConcurrent = 1, queue = 8)) { release.await(); true }
        val held = (1..9).map { async { net.ask() }.also { yield() } } // one runs, eight wait
        assertTrue(net.ask() is Reply.Busy)
        release.complete(Unit)
        assertEquals(List(9) { Reply.Ok(true) }, awaitAll(*held.toTypedArray()))
    }

    @Test
    fun `a critical address is never queued or refused`() = runBlocking<Unit> {
        val release = CompletableDeferred<Unit>()
        val net = network(ResourceProfile(maxConcurrent = 1, queue = 0), critical = setOf(mode)) { release.await(); true }
        val all = (1..4).map { async { net.ask() }.also { yield() } }
        assertTrue(all.none { it.isCompleted })
        release.complete(Unit)
        assertEquals(List(4) { Reply.Ok(true) }, awaitAll(*all.toTypedArray()))
    }

    @Test
    fun `the handler budget ends a slow handler before the caller's timeout`() = runBlocking<Unit> {
        val net = network(ResourceProfile(budgetMillis = 40)) { delay(2_000); true }
        val reply = net.ask(timeoutMillis = 5_000)
        assertEquals(Reply.TimedOut(40), reply)
    }

    @Test
    fun `a handler that throws or times out gives its slot back`() = runBlocking<Unit> {
        var n = 0
        val net = network(ResourceProfile(maxConcurrent = 1, queue = 0)) {
            when (++n) {
                1 -> error("boom")
                2 -> { delay(2_000); true }
                else -> true
            }
        }
        assertTrue(net.ask() is Reply.Failed)
        assertTrue(net.ask(timeoutMillis = 40) is Reply.TimedOut)
        assertEquals(Reply.Ok(true), net.ask())
    }

    @Test
    fun `a packet inside one capability is never held back by its own limit`() = runBlocking<Unit> {
        val release = CompletableDeferred<Unit>()
        var n = 0
        val rules = AccessRules.fromManifests(
            listOf(manifest("storage", ResourceProfile(maxConcurrent = 1, queue = 0), serves = setOf(mode), switchCalls = mapOf("calls" to setOf(mode)), calls = setOf(mode))),
        )
        val net = CoreRouter(supervisor, log, rules)
        net.serve(mode, EndpointHandler<Unit, Boolean> { if (++n == 1) release.await(); true })
        val localSender = Node("storage", "calls", "local.kt")
        val first = async { net.port(localSender).call<Unit, Boolean>(mode, Unit, 5_000) }
        yield()
        assertEquals(Reply.Ok(true), net.port(localSender).call<Unit, Boolean>(mode, Unit, 5_000))
        release.complete(Unit)
        assertEquals(Reply.Ok(true), first.await())
    }

    @Test
    fun `the router counts what is waiting and what it refused`() = runBlocking<Unit> {
        val release = CompletableDeferred<Unit>()
        val net = network(ResourceProfile(maxConcurrent = 1, queue = 1)) { release.await(); true }
        val running = async { net.ask() }
        yield()
        val waiting = async { net.ask() }
        yield()
        assertTrue(net.ask() is Reply.Busy)
        val router = net.levels().single { it.name == "storage/manifest.kt" }
        assertEquals(1, router.queued)
        assertEquals(1L, router.busy)
        // The hop that held the packet when it was refused, here the destination folder's switch, counts it as dropped.
        assertEquals(1L, net.levels().single { it.name == "storage/call-switch/call-switch-switch.kt" }.dropped)
        release.complete(Unit)
        awaitAll(running, waiting)
        assertEquals(0, net.levels().single { it.name == "storage/manifest.kt" }.queued)
    }

    @Test
    fun `the log says why a packet was refused`() = runBlocking<Unit> {
        val release = CompletableDeferred<Unit>()
        val net = network(ResourceProfile(maxConcurrent = 1, queue = 0)) { release.await(); true }
        val running = async { net.ask() }
        yield()
        net.ask()
        assertTrue(log.events.value.first().payload.contains("busy: 'storage' is at its limit: 1 running, 0 waiting"))
        release.complete(Unit)
        running.await()
    }

    // ---- the slots themselves ----

    @Test
    fun `slots go to normal waiters before bulk waiters`() = runBlocking<Unit> {
        val gate = Gate(ResourceProfile(maxConcurrent = 1, queue = 8))
        assertTrue(gate.enter(Priority.NORMAL, 1_000))
        val order = mutableListOf<String>()
        val bulk = launch { if (gate.enter(Priority.BULK, 5_000)) { order += "bulk"; gate.leave(Priority.BULK) } }
        yield()
        val normal = launch { if (gate.enter(Priority.NORMAL, 5_000)) { order += "normal"; gate.leave(Priority.NORMAL) } }
        yield()
        assertEquals(2, gate.queuedNow)
        gate.leave(Priority.NORMAL)
        bulk.join(); normal.join()
        assertEquals(listOf("normal", "bulk"), order)
        assertEquals(0, gate.runningNow)
    }

    @Test
    fun `a waiter that is cancelled leaves the lane and strands no slot`() = runBlocking<Unit> {
        val gate = Gate(ResourceProfile(maxConcurrent = 1, queue = 4))
        assertTrue(gate.enter(Priority.NORMAL, 1_000))
        val waiter = launch { gate.enter(Priority.NORMAL, 5_000) }
        yield()
        assertEquals(1, gate.queuedNow)
        waiter.cancel()
        waiter.join()
        assertEquals(0, gate.queuedNow)
        gate.leave(Priority.NORMAL)
        assertEquals(0, gate.runningNow)
        assertTrue(gate.enter(Priority.NORMAL, 0))
        assertFalse(gate.enter(Priority.NORMAL, 0))
    }

    @Test
    fun `an invalid profile is refused at once`() {
        val bad = listOf({ ResourceProfile(maxConcurrent = 0) }, { ResourceProfile(queue = -1) }, { ResourceProfile(budgetMillis = -1) })
        for (make in bad) {
            try { make(); throw AssertionError("expected an IllegalArgumentException") } catch (_: IllegalArgumentException) { /* expected */ }
        }
    }
}
