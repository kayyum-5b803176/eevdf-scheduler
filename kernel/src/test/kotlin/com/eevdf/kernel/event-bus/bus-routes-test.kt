package com.eevdf.kernel.eventbus

import com.eevdf.kernel.supervisor.CapabilityHealth
import com.eevdf.kernel.supervisor.Supervisor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The bus's read-only views for the event-log screen: who receives each topic, and the supervisor's health. They change nothing. */
class BusRoutesTest {

    private val tick  = Topic<Unit>("test.timer.tick")
    private val ask   = RequestTopic<String, String>("test.ask")

    @Test
    fun `routes lists each topic with its receivers, sorted by topic and receiver`() {
        val bus = EventBus(Supervisor())
        bus.subscribe(tick, "sound") { }
        bus.subscribe(tick, "alarm-ringer") { }
        bus.subscribe(tick, "alarm-ringer") { }
        bus.respondTo(ask, "task-storage") { it }

        val routes = bus.routes()

        assertEquals(listOf("test.ask", "test.timer.tick"), routes.map { it.topicName })
        assertEquals(listOf("alarm-ringer", "sound"), routes.first { it.topicName == "test.timer.tick" }.receivers)
        assertEquals(false, routes.first { it.topicName == "test.timer.tick" }.isRequest)
        assertEquals(listOf("task-storage"), routes.first { it.topicName == "test.ask" }.receivers)
        assertTrue(routes.first { it.topicName == "test.ask" }.isRequest)
    }

    @Test
    fun `routes is empty for a bus nobody has subscribed to, and reading it changes nothing`() {
        val bus = EventBus(Supervisor())
        assertTrue(bus.routes().isEmpty())
        bus.subscribe(tick, "sound") { }
        bus.routes(); bus.routes()
        assertEquals(1, bus.routes().size)
    }

    @Test
    fun `health reports a capability the supervisor has quarantined`() {
        val supervisor = Supervisor()
        val bus = EventBus(supervisor)
        repeat(3) { supervisor.recordHang("sound") }   // three failures in a row quarantine a capability

        assertEquals(CapabilityHealth.UNAVAILABLE, bus.health()["sound"]?.health)
    }
}
