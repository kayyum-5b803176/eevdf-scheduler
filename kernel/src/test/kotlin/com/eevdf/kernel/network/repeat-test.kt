package com.eevdf.kernel.network

import com.eevdf.kernel.eventbus.BusLog
import com.eevdf.kernel.supervisor.Supervisor
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** A call with an idempotency key is answered from memory the second time (7.62.0). */
class RepeatTest {

    private val ring = Address("alarm-ringer", "ring-now")
    private val sender = Node("task-wake", "alert", "alert-wakes.kt")
    private val log = BusLog()
    private val net = CoreRouter(Supervisor(), log)
    private val runs = AtomicInteger()

    private fun serve(handler: suspend (Fields) -> Boolean = { true }) =
        net.serve(ring, "ring.kt", EndpointHandler<Fields, Boolean> { runs.incrementAndGet(); handler(it) })

    private suspend fun call(key: String?, from: Node = sender, timeout: Long = 2000) =
        net.port(from).call<Fields, Boolean>(ring, Fields.of("task" to "Tea"), timeout, key)

    @Test
    fun `the same key from the same sender runs the handler once and answers the repeat from memory`() = runBlocking<Unit> {
        serve()
        assertEquals(true, call("wake-1").orNull())
        assertEquals(true, call("wake-1").orNull())
        assertEquals(1, runs.get())
        val repeat = log.events.value.first().packet!!
        assertEquals("wake-1", repeat.key)
        assertTrue(repeat.repeatOf > 0)
        assertTrue(repeat.reply, repeat.reply.contains("did not run again"))
        assertEquals(0L, log.events.value.last().packet!!.repeatOf)
    }

    @Test
    fun `no key means no memory, and a different key or a different sender runs for real`() = runBlocking<Unit> {
        serve()
        call(null); call(null)
        call("a"); call("b")
        call("a", from = Node("task-wake", "class-end", "class-ends.kt"))
        assertEquals(5, runs.get())
    }

    @Test
    fun `a failed call is not remembered, so the retry runs`() = runBlocking<Unit> {
        var first = true
        serve { if (first) { first = false; error("boom") } else true }
        assertTrue(call("k") is Reply.Failed)
        assertEquals(true, call("k").orNull())
        assertEquals(2, runs.get())
        assertEquals(true, call("k").orNull())
        assertEquals(2, runs.get())
    }

    @Test
    fun `a repeat that arrives while the first is still running waits for it and does not run again`() = runBlocking<Unit> {
        serve { delay(150); true }
        val first = async { call("slow") }
        delay(30)
        val second = async { call("slow") }
        assertEquals(true, first.await().orNull())
        assertEquals(true, second.await().orNull())
        assertEquals(1, runs.get())
    }

    @Test
    fun `an answer is forgotten after its window and the oldest is dropped past the capacity`() {
        var now = 0L
        val repeats = Repeats(capacity = 2, windowMillis = 1000, now = { now })
        val first = repeats.claim("a", 1)
        assertTrue(first.first)
        repeats.finish("a", first.entry, Repeats.Entry.Answer(true, "ok"))
        assertTrue(!repeats.claim("a", 2).first)
        now += 2_000_000_000L
        assertTrue("past its window it runs again", repeats.claim("a", 3).first)
        repeats.claim("b", 4); repeats.claim("c", 5)
        assertTrue("the oldest is gone", repeats.claim("a", 6).first)
    }

    @Test
    fun `the key travels in the header bytes`() {
        val header = PacketHeader(version = BUS_VERSION, packetId = 3, deadlineMillis = 5000, key = "wake-3101-1736")
        val back = (PayloadCodec.decode(PayloadCodec.encode(header, Fields.EMPTY)) as Decoded.Packet).header
        assertEquals("wake-3101-1736", back.key)
    }
}
