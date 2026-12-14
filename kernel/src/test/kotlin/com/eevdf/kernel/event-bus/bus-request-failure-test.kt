package com.eevdf.kernel.eventbus

import com.eevdf.kernel.supervisor.Supervisor
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** A request that failed is told apart, in the log, from one that was answered with nothing (7.31.0). */
class BusRequestFailureTest {

    private val ask = RequestTopic<String, String>("test.ask")

    private fun lastAnswerNote(bus: EventBus) = bus.log.value.first { it.payload.startsWith("←") }.payload

    @Test
    fun `an answerer that throws is logged as failed, not as an answer`() = runBlocking {
        val bus = EventBus(Supervisor())
        bus.respondTo(ask, "storage") { error("boom") }
        assertNull(bus.request(ask, "x", "caller"))
        assertEquals("← (failed or timed out)", lastAnswerNote(bus))
    }

    @Test
    fun `an answer is logged with its value`() = runBlocking {
        val bus = EventBus(Supervisor())
        bus.respondTo(ask, "storage") { "ok:$it" }
        assertEquals("ok:x", bus.request(ask, "x", "caller"))
        assertEquals("← ok:x", lastAnswerNote(bus))
    }

    @Test
    fun `a request with no answerer is logged as such`() = runBlocking {
        val bus = EventBus(Supervisor())
        assertNull(bus.request(ask, "x", "caller"))
        assertEquals("← (no responder registered)", lastAnswerNote(bus))
    }
}
