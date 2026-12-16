package com.eevdf.kernel.network

import com.eevdf.kernel.eventbus.BusLog
import com.eevdf.kernel.eventbus.PacketResult
import com.eevdf.kernel.supervisor.Supervisor
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The packet's own limits: hops allowed, time allowed, and cancelling the caller (7.63.0). */
class LimitsTest {

    private val far = Address("foreground-service", "claim", "claim-start")      // another capability, in a folder
    private val near = Address("task-wake", "alert", "show-card")                // the sender's own capability, in another folder
    private val sender = Node("task-wake", "class-end", "class-ends.kt")
    private val log = BusLog()
    private val runs = AtomicInteger()

    private fun net(hops: Int) = CoreRouter(Supervisor(), log, hopsAllowed = hops).also {
        it.serve(far, "controller.kt", EndpointHandler<Fields, Boolean> { runs.incrementAndGet(); true })
        it.serve(near, "alert-endpoints.kt", EndpointHandler<Fields, Boolean> { runs.incrementAndGet(); true })
    }

    @Test
    fun `a route longer than the hops the packet allows is refused before it is sent, and nothing runs`() = runBlocking<Unit> {
        val net = net(hops = 4)
        val reply = net.port(sender).call<Fields, Boolean>(far, Fields.EMPTY)       // switch, router, core, router, switch, endpoint = 6
        assertTrue(reply.toString(), reply is Reply.Failed)
        assertTrue((reply as Reply.Failed).reason, reply.reason.contains("the route needs 6 hops and the packet allows 4"))
        assertEquals(0, runs.get())
        val p = log.events.value.first().packet!!
        assertEquals(PacketResult.FAILED, p.result)
        assertEquals(4, p.hopsAllowed)
        assertTrue("it never left", p.hops.isEmpty())
    }

    @Test
    fun `a short route fits a small limit and the default limit fits every real route`() = runBlocking<Unit> {
        assertEquals(true, net(hops = 3).port(sender).call<Fields, Boolean>(near, Fields.EMPTY).orNull())   // switch, switch, endpoint
        assertEquals(true, net(hops = DEFAULT_HOPS_ALLOWED).port(sender).call<Fields, Boolean>(far, Fields.EMPTY).orNull())
    }

    @Test
    fun `a call with no time at all is timed out before it is sent`() = runBlocking<Unit> {
        val net = net(DEFAULT_HOPS_ALLOWED)
        val reply = net.port(sender).call<Fields, Boolean>(far, Fields.EMPTY, timeoutMillis = 0)
        assertTrue(reply is Reply.TimedOut)
        assertEquals(0, runs.get())
        assertEquals(PacketResult.NO_ANSWER, log.events.value.first().packet!!.result)
    }

    @Test
    fun `cancelling the caller cancels the work the endpoint is doing`() = runBlocking<Unit> {
        val started = AtomicBoolean(false)
        val cancelled = AtomicBoolean(false)
        val net = CoreRouter(Supervisor(), log)
        net.serve(far, "controller.kt", EndpointHandler<Fields, Boolean> {
            started.set(true)
            try { delay(30_000); true } catch (e: CancellationException) { cancelled.set(true); throw e }
        })
        val caller = launch { net.port(sender).call<Fields, Boolean>(far, Fields.EMPTY, timeoutMillis = 60_000) }
        while (!started.get()) delay(5)
        caller.cancel()
        caller.join()
        repeat(100) { if (!cancelled.get()) delay(10) }
        assertTrue("the endpoint's work was cancelled with its caller", cancelled.get())
        assertFalse(log.events.value.any { it.packet?.result == PacketResult.FAILED })
    }
}
