package com.eevdf.capabilities.eventlog

import com.eevdf.kernel.eventbus.BusRoute
import com.eevdf.kernel.eventbus.CapabilityManifest
import com.eevdf.kernel.eventbus.EventBus
import com.eevdf.kernel.eventbus.RequestTopic
import com.eevdf.kernel.eventbus.Topic
import com.eevdf.kernel.supervisor.Supervisor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The Rules tab's rows: declared senders and receivers, and the one-line note on a topic where the views disagree. */
class RulesViewTest {

    private val tick = Topic<Unit>("t.tick")
    private val ask = RequestTopic<String, String>("t.ask")

    private fun manifest(id: String, pub: Set<Topic<*>> = emptySet(), sub: Set<Topic<*>> = emptySet(),
                         asks: Set<RequestTopic<*, *>> = emptySet(), answers: Set<RequestTopic<*, *>> = emptySet()) =
        object : CapabilityManifest {
            override val capabilityId = id
            override val publishes = pub
            override val subscribes = sub
            override val asks = asks
            override val answers = answers
            override fun fallbackWhenUnavailable(topic: Topic<*>) {}
        }

    private fun bus(vararg m: CapabilityManifest) = EventBus(Supervisor()).also { it.declare(m.toList()) }

    @Test
    fun `the bus declares each topic with its senders and receivers and splits requests`() {
        val b = bus(manifest("a", pub = setOf(tick), asks = setOf(ask)), manifest("b", sub = setOf(tick), answers = setOf(ask)))
        val d = b.declared().associateBy { it.topicName }
        assertEquals(listOf("a"), d.getValue("t.tick").senders)
        assertEquals(listOf("b"), d.getValue("t.tick").receivers)
        assertTrue(d.getValue("t.ask").isRequest)
        assertEquals(listOf("a"), d.getValue("t.ask").senders)
        assertEquals(listOf("b"), d.getValue("t.ask").receivers)
    }

    @Test
    fun `a topic that agrees everywhere has no note`() {
        val b = bus(manifest("a", pub = setOf(tick)), manifest("b", sub = setOf(tick)))
        val rows = RulesView.rows(b.declared(), listOf(BusRoute("t.tick", listOf("b"), false)), mapOf("t.tick" to listOf("a")))
        assertEquals("", rows.single().note)
        assertEquals("sends: a", rows.single().sender)
        assertEquals("receives: b", rows.single().receiver)
    }

    @Test
    fun `declared but nobody receives, and declared but nobody sends, are flagged`() {
        val b = bus(manifest("a", pub = setOf(tick)), manifest("c", sub = setOf(Topic<Unit>("t.orphan"))))
        val rows = RulesView.rows(b.declared(), emptyList(), emptyMap()).associateBy { it.topic }
        assertEquals("Declared, but nobody receives it", rows.getValue("t.tick").note)
        assertEquals("Declared, but nobody sends it", rows.getValue("t.orphan").note)
    }

    @Test
    fun `a request nobody answers says so in request words`() {
        val rows = RulesView.rows(bus(manifest("a", asks = setOf(ask))).declared(), emptyList(), emptyMap())
        assertEquals("Declared, but nobody answers it", rows.single().note)
        assertTrue(rows.single().isRequest)
        assertEquals("asked by: a", rows.single().sender)
    }

    @Test
    fun `a sender seen in the log but missing from the manifests, and an unknown topic, are flagged`() {
        val b = bus(manifest("a", pub = setOf(tick)), manifest("b", sub = setOf(tick)))
        val rows = RulesView.rows(
            b.declared(), listOf(BusRoute("t.tick", listOf("b"), false)),
            mapOf("t.tick" to listOf("a", "z"), "t.new" to listOf("z")),
        ).associateBy { it.topic }
        assertEquals("Seen from z, not declared", rows.getValue("t.tick").note)
        assertEquals("Not declared in any manifest", rows.getValue("t.new").note)
        assertEquals("sends: z", rows.getValue("t.new").sender)
    }

    @Test
    fun `a live receiver the manifests do not name is flagged`() {
        val b = bus(manifest("a", pub = setOf(tick)), manifest("b", sub = setOf(tick)))
        val rows = RulesView.rows(b.declared(), listOf(BusRoute("t.tick", listOf("b", "q"), false)), mapOf("t.tick" to listOf("a")))
        assertEquals("Live receiver q is not declared", rows.single().note)
    }

    @Test
    fun `a request that is asked but has no registered answerer says so`() {
        val b = bus(manifest("a", asks = setOf(ask)), manifest("b", answers = setOf(ask)))
        val none = RulesView.rows(b.declared(), emptyList(), emptyMap()).single()
        assertEquals("Asked by a, but no answerer is registered now", none.note)
        val ok = RulesView.rows(b.declared(), listOf(BusRoute("t.ask", listOf("b"), true)), emptyMap()).single()
        assertEquals("", ok.note)
    }

    @Test
    fun `the traffic note names the hop where a packet was lost, stopped or failed, and is empty for a clean one`() {
        assertEquals("", TrafficNote.of("← true\npacket #10  all 6 hops passed"))
        assertEquals("", TrafficNote.of("→ x"))
        assertEquals(
            "Lost at endpoint:sound/cue/ring: entered, never answered",
            TrafficNote.of("← (timed out after 1000 ms)\npacket #12\n  ✓ core\n  ● endpoint:sound/cue/ring  LOST"),
        )
        assertEquals("Stopped at router:a", TrafficNote.of("← (denied)\npacket #11\n  ✓ switch:a/b\n  ✗ router:a  STOPPED"))
        assertEquals("Failed at endpoint:s/x/y", TrafficNote.of("← (failed: x)\npacket #3\n  ✗ endpoint:s/x/y  FAILED"))
    }
}
