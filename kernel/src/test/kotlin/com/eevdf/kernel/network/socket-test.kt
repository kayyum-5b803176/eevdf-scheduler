package com.eevdf.kernel.network

import com.eevdf.kernel.eventbus.BusLog
import com.eevdf.kernel.eventbus.CapabilityManifest
import com.eevdf.kernel.eventbus.Topic
import com.eevdf.kernel.supervisor.Supervisor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class SocketTest {

    private val double = Socket<Int, Int>(Address("math", "twice", "twice.read"), ifBroken = -1)
    private val log = BusLog()
    private val net = CoreRouter(Supervisor(), log)
    private val line = net.port(Node("screen", "row.kt")).connect(double)
    private fun stats() = net.sockets().single()

    @Test fun `it answers, and is counted`() {
        net.answer(double, "twice-switch.kt") { it * 2 }
        repeat(500) { assertEquals(it * 2, line.ask(it)) }
        assertEquals(500L, stats().lines.single().asked)
        assertEquals(0L, stats().lines.single().failed)
        assertEquals("screen", stats().lines.single().fromService)
    }

    @Test fun `asker first or box first, both work`() {
        assertEquals(-1, line.ask(4))
        assertEquals(SocketState.MISSING, stats().state)
        net.answer(double, "twice-switch.kt") { it * 2 }
        assertEquals(8, line.ask(4))
        assertEquals(SocketState.READY, stats().state)
    }

    @Test fun `a question that breaks the box costs only itself, and its counters say which and where`() {
        net.answer(double, "twice-switch.kt") { if (it == 7) error("seven") else it * 2 }
        repeat(100) { assertEquals(if (it == 7) -1 else it * 2, line.ask(it)) }
        assertEquals(1L, stats().lines.single().failed)
        val told = stats().lines.single()
        assertTrue(told.problem, told.problem.startsWith("seven (socket-test.kt:") && told.problem.endsWith("when asked: 7"))
        assertTrue(told.problemAtMs > 0)
    }

    @Test fun `a box that only fails is closed, asked no more, and never throws at the asker`() {
        var ran = 0
        net.answer(double, "twice-switch.kt") { ran++; error("broken") }
        repeat(1000) { assertEquals(-1, line.ask(it)) }
        assertEquals(Sockets.CLOSE_AFTER, ran)
        assertEquals(SocketState.CLOSED, stats().state)
        assertEquals(1000L, stats().lines.single().failed)
    }

    @Test fun `no question is in the log of the packets, good, failed or refused`() {
        log.record("something", "else", "kept")
        line.ask(1)
        net.answer(double, "twice-switch.kt") { if (it % 3 == 0) error("third") else it }
        repeat(20_000) { line.ask(it) }
        assertEquals(listOf("kept"), log.events.value.map { it.payload })
    }

    private fun hops(of: CoreRouter = net) = of.levels().associate { it.name to (it.received to it.dropped) }

    @Test fun `a connection passes every hop once, and its questions none`() {
        assertEquals(0L to 0L, hops()["core"])                                 // nothing answers there yet
        net.answer(double, "twice-switch.kt") { it * 2 }
        repeat(500) { line.ask(it) }
        net.port(Node("screen", "row.kt")).connect(double)                    // the same asker has its connection already
        assertEquals(mapOf("core" to (1L to 0L), "math/manifest.kt" to (1L to 0L), "math/twice/twice-switch.kt" to (1L to 0L), "screen/manifest.kt" to (1L to 0L)), hops())
        net.port(Node("screen", "list", "list.kt")).connect(double)
        assertEquals(listOf(2L, 1L, 2L), listOf("core", "screen/list/list-switch.kt", "math/twice/twice-switch.kt").map { hops().getValue(it).first })
    }

    @Test fun `inside one capability it passes the switches only, and a box has its switch before anybody asks`() {
        net.answer(double, "twice-switch.kt") { it * 2 }
        val before = hops()
        net.port(Node("math", "other", "other-switch.kt")).connect(double)
        assertEquals(before["core"] to before["math/manifest.kt"], hops()["core"] to hops()["math/manifest.kt"])
        assertEquals(1L, hops().getValue("math/other/other-switch.kt").first)
        val quiet = CoreRouter(Supervisor(), log).also { n -> n.answer(double, "twice-switch.kt") { it } }
        assertEquals(0L to 0L, hops(quiet)["math/twice/twice-switch.kt"])
    }

    @Test fun `a wrong type is a failure like any other`() {
        val wrong = Socket<String, Int>(double.address, ifBroken = -2)
        net.answer(double, "twice-switch.kt") { it * 2 }
        assertEquals(-2, net.port(Node("other", "x.kt")).connect(wrong).ask("four"))
    }

    @Test fun `watched, every question is kept, the last hundred`() {
        net.answer(double, "twice-switch.kt") { it * 2 }
        repeat(10) { line.ask(it) }
        assertEquals(0, stats().lines.single().seen.size)
        net.watch("math.twice.read", true)
        repeat(250) { line.ask(it) }
        assertEquals((150..249).map { "$it" to "${it * 2}" }, stats().lines.single().seen.map { it.question to it.answer })
        net.watch("math.twice.read", false)
        line.ask(1)
        assertEquals(100, stats().lines.single().seen.size)
    }

    @Test fun `the same asker gets the same line, and one box answers`() {
        assertTrue(net.port(Node("screen", "row.kt")).connect(double) === line)
        net.answer(double, "a.kt") { it }
        assertThrows(IllegalStateException::class.java) { net.answer(double, "b.kt") { it } }
    }

    @Test fun `the manifests decide who may ask and answer`() {
        fun manifest(id: String, serves: Set<Address> = emptySet(), calls: Set<Address> = emptySet()) = object : CapabilityManifest {
            override val capabilityId = id
            override val publishes = emptySet<Topic<*>>()
            override val subscribes = emptySet<Topic<*>>()
            override val serves = serves
            override val calls = calls
            override fun fallbackWhenUnavailable(topic: Topic<*>) = Unit
        }
        val strict = CoreRouter(Supervisor(), log, AccessRules.fromManifests(listOf(manifest("math", serves = setOf(double.address)), manifest("screen", calls = setOf(double.address)), manifest("thief"))))
        strict.answer(double, "twice-switch.kt") { it * 2 }
        assertEquals(6, strict.port(Node("screen", "row.kt")).connect(double).ask(3))
        assertEquals(-1, strict.port(Node("thief", "x.kt")).connect(double).ask(3))
        assertEquals("not allowed by thief/manifest.kt", strict.sockets().single().lines.first { it.fromService == "thief" }.problem)
        assertEquals(1L to 1L, hops(strict)["thief/manifest.kt"])              // stopped at its own router
        assertEquals(1L to 0L, hops(strict)["math/twice/twice-switch.kt"])     // only the one that may
        assertThrows(IllegalStateException::class.java) { strict.answer(Socket<Int, Int>(Address("math", "twice", "other.read"), 0), "x.kt") { it } }
    }

    @Test fun `a thousand boxes, asked from eight threads at once`() {
        val all = (0 until 1000).map { i -> Socket<Int, Int>(Address("box$i", "in", "n.read"), -1) }
        val lines = all.map { net.port(Node("many", "x.kt")).connect(it) }
        all.shuffled().forEachIndexed { i, s -> if (i % 97 != 13) net.answer(s, "x.kt") { it + 1 } }
        val missing = all.indices.count { i -> lines[i].ask(1) == -1 }
        assertEquals(11, missing)
        val wrong = java.util.concurrent.atomic.AtomicInteger()
        (1..8).map { Thread { for (n in 0 until 200) for (l in lines) if (l.ask(n) !in listOf(n + 1, -1)) wrong.incrementAndGet() }.also { it.start() } }.forEach { it.join() }
        assertEquals(0, wrong.get())
        assertEquals(1000L * 1601, net.sockets().filter { it.service.startsWith("box") }.sumOf { s -> s.lines.sumOf { it.asked } })
    }
}
