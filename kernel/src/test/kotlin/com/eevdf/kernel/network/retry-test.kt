package com.eevdf.kernel.network

import com.eevdf.kernel.eventbus.BusLog
import com.eevdf.kernel.supervisor.Supervisor
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** A call retries only when it asks to, only for a reply a retry can help, and only if the endpoint allows it (7.64.0). */
class RetryTest {

    private val address = Address("foreground-service", "claim-start")
    private val sender = Node("task-wake", "alert", "alert-wakes.kt")
    private val log = BusLog()
    private val runs = AtomicInteger()
    private val retry = Retry(times = 2, delayMillis = 1)

    /** An endpoint that is too slow on its first run (so the call times out) and quick on every later one. */
    private fun net(repeat: Repeat, failWith: Throwable? = null): CoreRouter = CoreRouter(Supervisor(), log).also {
        it.serve(address, "controller.kt", EndpointHandler<Fields, Boolean> {
            if (failWith != null) { runs.incrementAndGet(); throw failWith }
            if (runs.incrementAndGet() == 1) delay(500)
            true
        }, repeat)
    }

    private suspend fun CoreRouter.call(key: String? = null, retry: Retry? = this@RetryTest.retry) =
        port(sender).call<Fields, Boolean>(address, Fields.EMPTY, timeoutMillis = 40, key = key, retry = retry)

    @Test
    fun `a safe endpoint is retried after a timeout, and each attempt is its own row`() = runBlocking<Unit> {
        val reply = net(Repeat.SAFE).call()
        assertEquals(true, reply.orNull())
        assertEquals(2, runs.get())
        val packets = log.events.value.mapNotNull { it.packet }.reversed()
        assertEquals(listOf(1, 2), packets.map { it.attempt })
        assertEquals(listOf(3, 3), packets.map { it.attempts })
        assertTrue(packets.first().result.name == "NO_ANSWER" && packets.last().result.name == "OK")
    }

    @Test
    fun `a call that does not ask to retry is never retried, whatever the endpoint allows`() = runBlocking<Unit> {
        val reply = net(Repeat.SAFE).call(retry = null)
        assertTrue(reply is Reply.TimedOut)
        assertEquals(1, runs.get())
        assertEquals(1, log.events.value.size)
    }

    @Test
    fun `an endpoint that says never, or says nothing, is not retried`() = runBlocking<Unit> {
        assertTrue(net(Repeat.NEVER).call() is Reply.TimedOut)
        assertEquals(1, runs.get())
    }

    @Test
    fun `a once-only endpoint is retried only with a key`() = runBlocking<Unit> {
        assertTrue(net(Repeat.ONCE).call() is Reply.TimedOut)
        assertEquals("no key, no retry", 1, runs.get())
        runs.set(0)
        assertEquals(true, net(Repeat.ONCE).call(key = "wake-1").orNull())
        assertEquals(2, runs.get())
    }

    @Test
    fun `a reply a retry cannot help is not retried even by a safe endpoint`() = runBlocking<Unit> {
        val reply = net(Repeat.SAFE, failWith = IllegalStateException("boom")).call()
        assertTrue(reply is Reply.Failed)
        assertEquals(1, runs.get())
    }

    @Test
    fun `a call that works the first time is sent once and shows no retry`() = runBlocking<Unit> {
        val net = CoreRouter(Supervisor(), log)
        net.serve(address, "controller.kt", EndpointHandler<Fields, Boolean> { runs.incrementAndGet(); true }, Repeat.SAFE)
        assertEquals(true, net.port(sender).call<Fields, Boolean>(address, Fields.EMPTY, retry = retry).orNull())
        assertEquals(1, runs.get())
        val p = log.events.value.first().packet!!
        assertEquals(1, p.attempt)
        assertEquals(3, p.attempts)
    }

    @Test
    fun `the number of retries is limited`() {
        assertTrue(runCatching { Retry(times = 0) }.isFailure)
        assertTrue(runCatching { Retry(times = 6) }.isFailure)
        assertEquals(2, Retry().times)
    }
}
