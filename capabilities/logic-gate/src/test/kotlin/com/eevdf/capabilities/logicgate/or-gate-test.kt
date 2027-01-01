package com.eevdf.capabilities.logicgate

import com.eevdf.kernel.eventbus.BusLog
import com.eevdf.kernel.eventbus.CapabilityManifest
import com.eevdf.kernel.eventbus.Topic
import com.eevdf.kernel.network.AccessRules
import com.eevdf.kernel.network.Address
import com.eevdf.kernel.network.CoreRouter
import com.eevdf.kernel.network.Node
import com.eevdf.kernel.network.Plug
import com.eevdf.kernel.network.SlotBoard
import com.eevdf.kernel.supervisor.Supervisor
import org.junit.Assert.assertEquals
import org.junit.Test

/** Features that only this test knows: the box must work with any. */
class OrGateTest {
    private class Feature(val name: String, val say: (GateQuestion) -> GateInput) : CapabilityManifest {
        val address = Address(name, "$name.give")
        override val capabilityId = name
        override val shortName = name
        override val publishes: Set<Topic<*>> = emptySet()
        override val subscribes: Set<Topic<*>> = emptySet()
        override val serves = setOf(address)
        override val plugs = listOf(Plug(HiddenPlug.SLOT, name, call = address))
        override fun fallbackWhenUnavailable(topic: Topic<*>) {}
    }

    private val asker = object : CapabilityManifest {
        override val capabilityId = "asker"
        override val shortName = "asker"
        override val publishes: Set<Topic<*>> = emptySet()
        override val subscribes: Set<Topic<*>> = emptySet()
        override val calls = setOf(HiddenPlug.READ.address)
        override fun fallbackWhenUnavailable(topic: Topic<*>) {}
    }

    /** With the real rules: what no manifest allows is refused. */
    private fun ask(vararg features: Feature): GateOutput {
        val manifests = listOf(LogicGateManifest, asker) + features
        val net = CoreRouter(Supervisor(), BusLog(), AccessRules.fromManifests(manifests))
        LogicGateStart(net, SlotBoard(manifests))
        features.forEach { net.answer(GatePlug.input(it.address), "test.kt", it.say) }
        val items = listOf(Item("group", null, null, true), Item("inside", "group", null, false), Item("free", null, null, false))
        return net.port(Node("asker", "test.kt")).connect(HiddenPlug.READ).ask(GateQuestion(items.map { it.id }, items, emptyList(), 0L))
    }

    private fun yes(name: String, vararg ids: String, until: Long = Long.MAX_VALUE) = Feature(name, { GateInput(true, ids.toSet(), until = until) })
    private val withGroup = Feature("parents", { q -> GateInput(true, q.items.filter { it.parent in q.said }.map { it.id }.toSet()) })

    @Test fun `nobody says anything`() = ask().let { assertEquals(true, it.known); assertEquals(emptyMap<String, Any>(), it.by) }

    @Test fun `one yes is enough and it is known who said it`() = assertEquals(mapOf("free" to setOf("one", "two"), "group" to setOf("two")), ask(yes("one", "free"), yes("two", "free", "group")).by)

    @Test fun `a feature builds on what others said, also when it is asked first`() = assertEquals(setOf("group", "inside"), ask(withGroup, yes("one", "group")).by.keys)

    @Test fun `a feature that crashes is missing and the others go on`() {
        val answer = ask(Feature("broken", { error("boom") }), yes("one", "group"), withGroup)
        assertEquals(setOf("group", "inside"), answer.by.keys)
        assertEquals(setOf("broken"), answer.missing)
    }

    @Test fun `a yes for one tab stays on that tab`() {
        val answer = ask(Feature("tab", { GateInput(true, emptySet(), mapOf("schedule" to setOf("free"))) }))
        assertEquals(emptySet<String>(), answer.by.keys)
        assertEquals(mapOf("schedule" to setOf("free")), answer.on.mapValues { it.value.toSet() })
    }

    @Test fun `it looks again at the earliest time`() = assertEquals(5L, ask(yes("one", "free", until = 9L), yes("two", "free", until = 5L)).until)
}
