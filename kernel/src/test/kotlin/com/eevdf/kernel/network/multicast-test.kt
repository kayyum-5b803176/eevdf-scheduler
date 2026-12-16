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
