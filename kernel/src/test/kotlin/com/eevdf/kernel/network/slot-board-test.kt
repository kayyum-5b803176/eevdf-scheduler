package com.eevdf.kernel.network

import com.eevdf.kernel.eventbus.BusLog
import com.eevdf.kernel.eventbus.CapabilityManifest
import com.eevdf.kernel.eventbus.Topic
import com.eevdf.kernel.supervisor.Supervisor
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SlotBoardTest {
    private open class M(override val capabilityId: String) : CapabilityManifest {
        override val publishes: Set<Topic<*>> = emptySet()
        override val subscribes: Set<Topic<*>> = emptySet()
        override fun fallbackWhenUnavailable(topic: Topic<*>) = Unit
    }

    private val stop = Address("shutdown", "app.stop")
    private val other = Address("shutdown", "app.start")
    private val settings = object : M("settings") { override val slots = mapOf("settings.menu" to "an entry") }
    private val shutdown = object : M("shutdown") {
        override val serves = setOf(stop, other)
        override val plugs = listOf(Plug("settings.menu", "Shut down", call = stop), Plug("backup.after", "After", call = other))
    }
    private val adb = object : M("adb") { override val plugs = listOf(Plug("settings.menu", "Commands", opens = "a.b.C")) }
    private val all = listOf(shutdown, settings, adb)

    @Test fun `a slot holds what was plugged into it, by the name of the capability`() {
        assertEquals(listOf("Commands", "Shut down"), SlotBoard(all).plugs("settings.menu").map { it.label })
        assertEquals(emptyList<Plug>(), SlotBoard(all).plugs("nobody"))
    }

    @Test fun `the owner of a slot may send what is plugged into it, and nothing else of that capability`() = runBlocking {
        val net = CoreRouter(Supervisor(), BusLog(), AccessRules.fromManifests(all))
        for (a in listOf(stop, other)) net.serve(a, "f.kt", EndpointHandler<Fields, Fields> { _ -> Fields.EMPTY })
        val port = net.port(Node("settings", "page.kt"))
        assertTrue(port.call<Fields, Fields>(stop, Fields.EMPTY) is Reply.Ok)
        assertTrue(port.call<Fields, Fields>(other, Fields.EMPTY) !is Reply.Ok)
    }

    @Test(expected = IllegalArgumentException::class) fun `a plug does one thing`() { Plug("settings.menu", "Both", call = stop, opens = "a.b.C") }

    // ── A slot that asks for commands (7.91.0) ──

    private val sync = object : M("sync") {
        override val slots = mapOf("sync.connection" to "a way")
        override val slotCalls = mapOf("sync.connection" to setOf("radio.read"))
    }
    private val cable = object : M("cable") {
        override val serves = setOf(Address("cable", "radio.read"), Address("cable", "devices.write"))
        override val plugs = listOf(Plug("sync.connection", "Cable", answers = "cable"))
        override val multicastPublishes = setOf(Multicasts.RADIO_CHANGED)
    }

    @Test fun `the owner may ask who is plugged in for the slot's commands, from any folder, and nothing else`() = runBlocking {
        val net = CoreRouter(Supervisor(), BusLog(), AccessRules.fromManifests(listOf(sync, cable)))
        for (a in cable.serves) net.serve(a, "f.kt", EndpointHandler<Fields, Fields> { _ -> Fields.EMPTY })
        for (port in listOf(net.port(Node("sync", "page.kt")), net.port(Node("sync", "link", "line.kt")))) {
            assertTrue(port.call<Fields, Fields>(Address("cable", "radio.read"), Fields.EMPTY) is Reply.Ok)
            assertTrue(port.call<Fields, Fields>(Address("cable", "devices.write"), Fields.EMPTY) !is Reply.Ok)
        }
        assertEquals(setOf(Address("cable", "radio.read")), SlotBoard(listOf(sync, cable)).opened(sync))
    }

    @Test fun `a report says who sent it`() = runBlocking {
        val hears = Address("listener", "radio.changed")
        val listener = object : M("listener") { override val serves = setOf(hears); override val multicastSubscribes = setOf(Multicasts.RADIO_CHANGED) }
        val net = CoreRouter(Supervisor(), BusLog(), AccessRules.fromManifests(listOf(cable, listener)))
        var from = ""
        net.serve(hears, "f.kt", EndpointHandler<Fields, Unit> { f -> from = f.sender })
        net.subscribe(Multicasts.RADIO_CHANGED, hears)
        net.port(Node("cable", "c.kt")).multicast(Multicasts.RADIO_CHANGED, Fields.EMPTY).await()
        assertEquals("cable", from)
        assertEquals("", Fields.EMPTY.sender)
    }
}
