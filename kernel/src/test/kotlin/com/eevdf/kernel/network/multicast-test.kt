package com.eevdf.kernel.network

import com.eevdf.kernel.eventbus.BusLog
import com.eevdf.kernel.eventbus.CapabilityManifest
import com.eevdf.kernel.eventbus.PacketResult
import com.eevdf.kernel.eventbus.Topic
import com.eevdf.kernel.supervisor.Supervisor
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A true multicast (7.65.0): one send, one copy per member, each on its own. */
class MulticastTest {

    private val running = Multicast("timer", "running-changed")
    private val owner = Node("task-list-screen", "timer-owner-host.kt")
    private val log = BusLog()
    private val net = CoreRouter(Supervisor(), log)
    private val got = java.util.concurrent.ConcurrentHashMap<String, AtomicInteger>()

    private fun member(service: String, handler: suspend (Fields) -> Unit = {}): Address {
        val address = Address(service, "timer-changed")
        net.serve(address, "$service.kt", EndpointHandler<Fields, Unit> { got.getOrPut(service) { AtomicInteger() }.incrementAndGet(); handler(it) })
        net.subscribe(running, address)
        return address
    }

    private val payload = Fields.of("running" to true, "task" to "Tea")

    @Test
    fun `one send reaches every member, and the sender gets a receipt and no reply`() = runBlocking<Unit> {
        member("task-wake"); member("call-autoswitch"); member("view-model")
        val receipt = net.port(owner).multicast(running, payload)
        assertEquals(3, receipt.members)
        assertNull(receipt.refused)
        val ended = receipt.await()
        assertTrue(ended.all { it.reply is Reply.Ok })
        assertEquals(setOf("task-wake", "call-autoswitch", "view-model"), got.keys)
        assertTrue(got.values.all { it.get() == 1 })
    }

    @Test
    fun `a slow member does not hold the sender and the others are not held by it`() = runBlocking<Unit> {
        member("slow") { delay(300) }
        member("quick")
        val began = System.nanoTime()
        val receipt = net.port(owner).multicast(running, payload)
        assertTrue("the sender is not held", (System.nanoTime() - began) / 1_000_000 < 100)
        delay(100)
        assertEquals("the quick member already has it", 1, got["quick"]?.get())
        receipt.await()
        assertTrue(receipt.done)
    }

    @Test
    fun `a member that throws, or times out, loses only its own copy and nothing is thrown at the sender`() = runBlocking<Unit> {
        member("broken") { error("boom") }
        member("hung") { delay(10_000) }
        member("fine")
        val receipt = net.port(owner).multicast(running, payload, timeoutMillis = 60)
        val ended = receipt.await()
        val byService = ended.associate { it.member.service to it.reply }
        assertTrue(byService["broken"] is Reply.Failed)
        assertTrue(byService["hung"] is Reply.TimedOut)
        assertTrue(byService["fine"] is Reply.Ok)
        assertEquals(1, got["fine"]?.get())
    }

    @Test
    fun `a multicast nobody joined ends at once with no members, and leaving stops delivery`() = runBlocking<Unit> {
        assertEquals(0, net.port(owner).multicast(running, payload).also { it.await() }.members)
        val a = member("a"); member("b")
        net.port(owner).multicast(running, payload).await()
        net.unsubscribe(running, a)
        net.port(owner).multicast(running, payload).await()
        assertEquals(1, got["a"]?.get())
        assertEquals(2, got["b"]?.get())
        net.unsubscribeAll("b")
        assertTrue(net.membersOf(running).isEmpty())
    }

    @Test
    fun `joining twice is the same as once`() = runBlocking<Unit> {
        val a = member("a")
        net.subscribe(running, a)
        net.port(owner).multicast(running, payload).await()
        assertEquals(1, got["a"]?.get())
    }

    @Test
    fun `the log has one row for the send with every member's ending`() = runBlocking<Unit> {
        member("good"); member("bad") { error("boom") }
        net.port(owner).multicast(running, payload).await()
        val row = log.events.value.first()
        assertNull(row.packet)
        val m = row.multicast!!
        assertEquals("running-changed", m.name)
        assertEquals("multicast/timer/running-changed", m.address)
        assertEquals("task-list-screen", m.fromService)
        assertNull(m.refused)
        assertEquals(mapOf("good" to PacketResult.OK, "bad" to PacketResult.FAILED), m.members.associate { it.service to it.result })
        assertTrue(row.payload, row.payload.contains("delivered to 1 of 2"))
    }

    private fun manifest(id: String, publishes: Set<Multicast> = emptySet(), subscribes: Set<Multicast> = emptySet(), serves: Set<Address> = emptySet()) = object : CapabilityManifest {
        override val capabilityId = id
        override val publishes: Set<Topic<*>> = emptySet()
        override val subscribes: Set<Topic<*>> = emptySet()
        override val multicastPublishes = publishes
        override val multicastSubscribes = subscribes
        override val serves = serves
        override fun fallbackWhenUnavailable(topic: Topic<*>) {}
    }

    @Test
    fun `only the declared publisher may send, and only a declared subscriber may join`() = runBlocking<Unit> {
        val member = Address("task-wake", "timer-changed")
        val rules = AccessRules.fromManifests(listOf(
            manifest("task-list-screen", publishes = setOf(running)),
            manifest("task-wake", subscribes = setOf(running), serves = setOf(member)),
            manifest("stranger"),
        ))
        val net = CoreRouter(Supervisor(), log, rules)
        net.serve(member, "wake.kt", EndpointHandler<Fields, Unit> { got.getOrPut("task-wake") { AtomicInteger() }.incrementAndGet() })
        net.subscribe(running, member)
        assertEquals(1, net.port(owner).multicast(running, payload).also { it.await() }.members)

        val refused = net.port(Node("stranger", "x.kt")).multicast(running, payload)
        assertTrue(refused.refused is Reply.Denied)
        assertEquals(0, refused.members)
        assertEquals(1, got["task-wake"]?.get())
        assertEquals(PacketResult.DENIED, log.events.value.first().multicast!!.refused)

        val intruder = runCatching { net.subscribe(running, Address("stranger", "x")) }
        assertTrue(intruder.isFailure)
    }

    @Test
    fun `a member whose service is quarantined is skipped and the others still get it`() = runBlocking<Unit> {
        val supervisor = Supervisor()
        val net = CoreRouter(supervisor, log)
        val bad = Address("bad", "timer-changed"); val good = Address("good", "timer-changed")
        net.serve(bad, "bad.kt", EndpointHandler<Fields, Unit> { error("boom") })
        net.serve(good, "good.kt", EndpointHandler<Fields, Unit> { got.getOrPut("good") { AtomicInteger() }.incrementAndGet() })
        net.subscribe(running, bad); net.subscribe(running, good)
        repeat(5) { net.port(owner).multicast(running, payload).await() }
        assertFalse(supervisor.isAvailable("bad"))
        assertEquals(5, got["good"]?.get())
        val last = net.port(owner).multicast(running, payload).await().associate { it.member.service to it.reply }
        assertTrue(last["bad"] is Reply.Unavailable)
        assertTrue(last["good"] is Reply.Ok)
    }
}

/** Soft-state membership, suspension and limits (7.66.0). */
class MulticastHealthTest {
    private val group = Multicast("timer", "running-changed")
    private val owner = Node("task-list-screen", "timer-owner-host.kt")
    private val log = BusLog()
    private val net = CoreRouter(Supervisor(), log)
    private val got = java.util.concurrent.ConcurrentHashMap<String, AtomicInteger>()
    private val payload = Fields.of("running" to true)

    private fun member(service: String, handler: suspend (Fields) -> Unit = {}): Address {
        val a = Address(service, "timer-changed")
        net.serve(a, "$service.kt", EndpointHandler<Fields, Unit> { got.getOrPut(service) { AtomicInteger() }.incrementAndGet(); handler(it) })
        assertTrue(net.subscribe(group, a))
        return a
    }

    @Test
    fun `a member that never reports is dropped on the third missed round, one that reports stays`() {
        val quiet = member("quiet"); val alive = member("alive")
        repeat(6) { net.membershipRound(); net.report(group, alive) }
        assertEquals(listOf(alive), net.membersOf(group))
        assertFalse(quiet in net.membersOf(group))
    }

    @Test
    fun `a member keeps its place for two missed rounds`() {
        val m = member("slowpoke")
        net.membershipRound(); net.membershipRound()
        assertEquals(listOf(m), net.membersOf(group))
    }

    @Test
    fun `a copy that was delivered also counts as a report`() = runBlocking<Unit> {
        val m = member("busybody")
        repeat(5) { net.port(owner).multicast(group, payload).await(); net.membershipRound() }
        assertEquals(listOf(m), net.membersOf(group))
    }

    @Test
    fun `three failed copies in a row suspend a member, it is skipped, and a report brings it back`() = runBlocking<Unit> {
        var broken = true
        val m = member("flaky") { if (broken) error("boom") }
        member("fine")
        repeat(3) { net.port(owner).multicast(group, payload).await() }
        assertEquals(listOf(m), net.suspendedIn(group))
        val before = got["flaky"]!!.get()
        val skipped = net.port(owner).multicast(group, payload).await().associate { it.member.service to it.reply }
        assertTrue(skipped["flaky"] is Reply.Unavailable)
        assertEquals("a suspended member gets no copy", before, got["flaky"]!!.get())
        assertTrue(skipped["fine"] is Reply.Ok)
        val row = log.events.value.first().multicast!!
        assertTrue(row.members.first { it.service == "flaky" }.note.contains("suspended"))

        broken = false
        net.report(group, m)
        assertTrue(net.suspendedIn(group).isEmpty())
        // the supervisor's own quarantine is a separate rule and may still refuse it; what ends here is the group's suspension
        net.port(owner).multicast(group, payload).await()
        assertFalse(log.events.value.first().multicast!!.members.any { it.note.contains("suspended") })
    }

    @Test
    fun `one success between failures keeps a member from being suspended`() = runBlocking<Unit> {
        var fail = true
        member("sometimes") { if (fail) error("boom") }
        repeat(2) { net.port(owner).multicast(group, payload).await() }
        fail = false
        net.port(owner).multicast(group, payload).await()
        fail = true
        repeat(2) { net.port(owner).multicast(group, payload).await() }
        assertTrue(net.suspendedIn(group).isEmpty())
    }

    @Test
    fun `a full group tells the next member no and goes on as it was`() = runBlocking<Unit> {
        repeat(MulticastRules.MAX_MEMBERS) { member("m$it") }
        val extra = Address("extra", "timer-changed")
        net.serve(extra, "extra.kt", EndpointHandler<Fields, Unit> { })
        assertFalse(net.subscribe(group, extra))
        assertEquals(MulticastRules.MAX_MEMBERS, net.membersOf(group).size)
        assertTrue(net.subscribe(group, Address("m0", "timer-changed")))
        assertTrue(net.port(owner).multicast(group, payload).await().all { it.reply is Reply.Ok })
    }

    @Test
    fun `too many sends still being delivered are refused as busy, and the slot comes back`() = runBlocking<Unit> {
        // On this one thread no copy can end before all the sends are made, however slow the machine is.
        val net = CoreRouter(Supervisor(), log, scope = kotlinx.coroutines.CoroutineScope(coroutineContext[kotlin.coroutines.ContinuationInterceptor]!! + kotlinx.coroutines.SupervisorJob()))
        val slow = Address("slow", "timer-changed")
        net.serve(slow, "slow.kt", EndpointHandler<Fields, Unit> { delay(20) })
        net.subscribe(group, slow)
        val open = (1..MulticastRules.MAX_SENDS_IN_FLIGHT).map { net.port(owner).multicast(group, payload) }
        val over = net.port(owner).multicast(group, payload)
        assertTrue(over.refused is Reply.Busy)
        assertEquals(PacketResult.BUSY, log.events.value.first().multicast!!.refused)
        open.forEach { it.await() }
        assertNull(net.port(owner).multicast(group, payload).also { it.await() }.refused)
    }
}

/** Sequence numbers, gap detection and the repair hint (7.67.0). */
class MulticastSequenceTest {
    private val group = Multicast("timer", "running-changed")
    private val owner = Node("task-list-screen", "timer-owner-host.kt")
    private val log = BusLog()
    private val net = CoreRouter(Supervisor(), log)
    private val seen = java.util.concurrent.CopyOnWriteArrayList<Pair<Long?, Long>>()
    private val watch = SequenceWatch()
    private val verdicts = java.util.concurrent.CopyOnWriteArrayList<SequenceWatch.Verdict>()
    private var failNext = false

    private fun member(service: String = "task-wake"): Address {
        val a = Address(service, "timer-changed")
        net.serve(a, "$service.kt", EndpointHandler<Fields, Unit> {
            if (failNext) error("boom")
            seen += it.sequence to it.missedCopies; verdicts += watch.accept(it); it.boolean("running")
        })
        net.subscribe(group, a)
        return a
    }

    private fun send(who: Node = owner, running: Boolean = true) = net.port(who).multicast(group, Fields.of("running" to running))

    @Test
    fun `each copy carries the send's number, counted per publisher`() = runBlocking<Unit> {
        member()
        send().await(); send().await()
        send(Node("other", "o.kt")).await()
        assertEquals(listOf<Long?>(1, 2, 1), seen.map { it.first })
        assertTrue(seen.all { it.second == 0L })
        assertEquals(2L, log.events.value[1].multicast!!.sequence)
    }

    @Test
    fun `a member that missed a copy is told how many, and the log says so`() = runBlocking<Unit> {
        member()
        send().await()
        failNext = true; send().await(); send().await()
        failNext = false
        send().await()
        assertEquals(listOf<Long?>(1, 4), seen.map { it.first })
        assertEquals(2L, seen.last().second)
        assertEquals(2L, log.events.value.first().multicast!!.members.single().missedBefore)
    }

    @Test
    fun `the member's own watch sees the same gap and ignores a stale or repeated copy`() {
        val w = SequenceWatch()
        fun f(n: Long) = Fields.of("running" to true).withMulticast(n, 0)
        assertEquals(0L, w.accept(f(5)).missed)
        assertTrue(w.accept(f(8)).gap)
        assertEquals(2L, SequenceWatch().also { it.accept(f(1)) }.accept(f(4)).missed)
        assertTrue(w.accept(f(8)).stale)
        assertTrue(w.accept(f(6)).stale)
        assertFalse(w.accept(f(9)).gap)
        assertFalse(w.accept(Fields.of("running" to true)).stale)
    }

    @Test
    fun `a member that joins late missed nothing, and the reserved fields are not reported as ignored`() = runBlocking<Unit> {
        send().await(); send().await()
        member()
        send().await()
        assertEquals(listOf<Long?>(3), seen.map { it.first })
        assertEquals(0L, seen.single().second)
        assertTrue(Fields.of("a" to 1).withMulticast(1, 0).unread() == setOf("a"))
    }

    @Test
    fun `a refused send uses no number, and a typed payload still gets one in the log`() = runBlocking<Unit> {
        val rules = AccessRules.fromManifests(listOf(object : CapabilityManifest {
            override val capabilityId = "task-list-screen"
            override val publishes: Set<Topic<*>> = emptySet()
            override val subscribes: Set<Topic<*>> = emptySet()
            override val multicastPublishes = setOf(group)
            override fun fallbackWhenUnavailable(topic: Topic<*>) {}
        }, object : CapabilityManifest {
            override val capabilityId = "stranger"
            override val publishes: Set<Topic<*>> = emptySet()
            override val subscribes: Set<Topic<*>> = emptySet()
            override fun fallbackWhenUnavailable(topic: Topic<*>) {}
        }))
        val strict = CoreRouter(Supervisor(), log, rules)
        assertEquals(0L, strict.port(Node("stranger", "x.kt")).multicast(group, "hello").sequence)
        assertEquals(1L, strict.port(owner).multicast(group, "typed").also { it.await() }.sequence)
    }
}

class MulticastNamesTest {
    @Test
    fun `the timer's multicast has one agreed name`() {
        assertEquals("multicast/timer/changed", Multicasts.TIMER_RUNNING_CHANGED.toString())
    }
}
