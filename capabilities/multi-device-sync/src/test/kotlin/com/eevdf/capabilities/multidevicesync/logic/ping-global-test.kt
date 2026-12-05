package com.eevdf.capabilities.multidevicesync.logic

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.sync.Mutex
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

/**
 * The global-setting transport of the multiuser ping: the codec, the registry, a ping going from one Android user to
 * another through a shared settings table, the receiver's rules (nothing stale, background state, stop), the missing-
 * permission case, a refused write, and the keep-alive claims. Android is replaced by [FakeSettings].
 */
class PingGlobalTest {

    /** One settings table shared by every user, like Settings.Global; each user has its own permission. */
    private class FakeSettings {
        val table = ConcurrentHashMap<String, String>()
        val observers = CopyOnWriteArrayList<() -> Unit>()
        fun storeFor(userId: Int, canWrite: Boolean = true) = object : GlobalPingStore {
            @Volatile var refuse = false
            @Volatile override var lastError: String? = null
            override fun get(key: String) = table[key]
            override fun put(key: String, value: String): Boolean {
                if (refuse || !canWrite) { lastError = "SecurityException: not allowed"; return false }
                table[key] = value
                observers.forEach { it() }
                return true
            }
            override fun writeProblem() =
                if (canWrite) null else "adb shell pm grant --user $userId com.example android.permission.WRITE_SECURE_SETTINGS"
            override fun observe(onChange: () -> Unit): () -> Unit { observers.add(onChange); return { observers.remove(onChange) } }
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    @After fun tearDown() { scope.cancel() }

    private class User(
        val id: Int, store: GlobalPingStore, scope: CoroutineScope,
        maxRunMs: Long = 2_500L, maxListenMs: Long = 60_000L, maxFailures: Int = 2,
    ) {
        @Volatile var onScreen = true
        val keepAlive = CopyOnWriteArrayList<Boolean>()
        val listenAlive = CopyOnWriteArrayList<Boolean>()
        val tool = PingTool(
            clock = { System.currentTimeMillis() }, scope = scope, lock = Mutex(),
            syncEnabled = { false }, database = { error("the global transport never touches the database") },
            memberId = { "m$id" }, memberName = { "user-$id" }, phoneId = { null },
            push = { error("the global transport never pushes") },
            appOnScreen = { onScreen }, store = MemoryPingLogStore(), maxRunMs = maxRunMs,
            keepAlive = { keepAlive.add(it) }, maxFailuresInRow = maxFailures,
            global = GlobalPingChannel(store, id),
            listenKeepAlive = { listenAlive.add(it) }, maxListenMs = maxListenMs,
        ).also { it.setTransport(PingTransport.GLOBAL) }
    }

    private fun eventually(what: String, check: () -> Boolean) {
        val until = System.currentTimeMillis() + 8_000
        while (System.currentTimeMillis() < until) { if (check()) return; Thread.sleep(20) }
        throw AssertionError("timed out waiting for: $what")
    }

    @Test fun `the value survives a name with bars and rejects damage`() {
        val v = GlobalPingCodec.encode(7, 123L, true, "Pixel | user 10")
        val r = GlobalPingCodec.decode(10, v)!!
        assertEquals("Pixel | user 10", r.name)
        assertEquals(7L, r.seq); assertEquals(123L, r.sentAt); assertTrue(r.running)
        assertEquals("global:10", r.member)
        assertEquals(GlobalPingCodec.DEVICE, r.phone)
        assertNull(GlobalPingCodec.decode(1, "garbage"))
        assertNull(GlobalPingCodec.decode(1, "v1|x|2|1|n"))
        assertNull(GlobalPingCodec.decode(1, null))
        assertEquals(setOf(0, 10), GlobalPingCodec.parseRegistry("10, 0,x,-3,10"))
    }

    @Test fun `sending registers the user once and the other users are read`() {
        val fake = FakeSettings()
        val a = GlobalPingChannel(fake.storeFor(0), 0)
        val b = GlobalPingChannel(fake.storeFor(10), 10)
        assertTrue(a.send(1, 100L, true, "A")); assertTrue(a.send(2, 200L, true, "A"))
        assertTrue(b.send(1, 150L, true, "B"))
        assertEquals("0,10", fake.table[GlobalPingCodec.REGISTRY_KEY])
        assertEquals(listOf("B"), a.readOthers().map { it.name })
        assertEquals(2L, a.own()!!.seq)
        assertTrue(a.readOthers().none { it.member == "global:0" })
    }

    @Test fun `a ping goes from one user to another, with delay, state and stop`() {
        val fake = FakeSettings()
        val a = User(0, fake.storeFor(0), scope)
        val b = User(10, fake.storeFor(10), scope)
        b.tool.setScreenWatch(true)
        a.tool.start(1)
        eventually("B logged a ping") { b.tool.logState.value.entries.any { it.kind == PingEntry.Kind.RECEIVED } }
        val got = b.tool.logState.value.entries.first { it.kind == PingEntry.Kind.RECEIVED }
        assertEquals("user-0", got.senderName)
        assertTrue("one clock: the delay is measured", got.delayMs >= 0L)
        assertEquals("app open", got.receiverState)
        assertTrue(GlobalPingCodec.isGlobalMember(got.member))
        assertEquals("the sender card shows", "user-0", b.tool.logState.value.senders.single().name)
        assertTrue("A never logs itself", a.tool.logState.value.entries.isEmpty())

        b.onScreen = false
        a.tool.stop()
        eventually("B saw the stop") { b.tool.logState.value.entries.first().kind == PingEntry.Kind.STOPPED }
        assertEquals("app in background", b.tool.logState.value.entries.first().receiverState)
        assertEquals(false, b.tool.logState.value.senders.single().running)
    }

    @Test fun `a row that was already there when watching began is not logged as a new ping`() {
        val fake = FakeSettings()
        // A sender that was killed long ago left a "running" row behind.
        GlobalPingChannel(fake.storeFor(0), 0).send(41, 1_000L, true, "user-0")
        val b = User(10, fake.storeFor(10), scope)
        b.tool.setScreenWatch(true)
        eventually("the old row shows on the sender card") { b.tool.logState.value.senders.isNotEmpty() }
        Thread.sleep(300)
        assertTrue("nothing logged for it", b.tool.logState.value.entries.isEmpty())
        // The next real ping is logged, and the gap from the old number is not reported as missed.
        GlobalPingChannel(fake.storeFor(0), 0).send(42, System.currentTimeMillis(), true, "user-0")
        eventually("the new ping is logged") { b.tool.logState.value.entries.isNotEmpty() }
        assertEquals(listOf(PingEntry.Kind.RECEIVED), b.tool.logState.value.entries.map { it.kind })
    }

    @Test fun `without the adb permission the ping does not start and says what to run`() {
        val fake = FakeSettings()
        val a = User(0, fake.storeFor(0, canWrite = false), scope)
        a.tool.start(1)
        assertEquals(false, a.tool.ui.value.running)
        val note = a.tool.ui.value.note!!
        assertTrue(note, note.contains("adb shell pm grant --user 0") && note.contains("WRITE_SECURE_SETTINGS"))
        assertTrue("no service was claimed", a.keepAlive.isEmpty())
        a.tool.refreshSetup()
        assertNotNull(a.tool.ui.value.globalProblem)
    }

    @Test fun `a refused write is retried and then stops the run with the system's error`() {
        val fake = FakeSettings()
        val store = fake.storeFor(0)
        val a = User(0, store, scope)
        a.tool.start(1)
        eventually("sending") { a.tool.ui.value.seq >= 1 }
        store.javaClass.getDeclaredField("refuse").apply { isAccessible = true }.setBoolean(store, true)
        eventually("stopped for the refusals") { !a.tool.ui.value.running }
        val note = a.tool.ui.value.note!!
        assertTrue(note, note.startsWith("Stopped —") && note.contains("SecurityException"))
        eventually("claim released") { a.keepAlive.toList().let { it.count { x -> x } == it.count { x -> !x } } }
    }

    @Test fun `a global ping needs no sync`() {
        val fake = FakeSettings()
        val a = User(0, fake.storeFor(0), scope)
        a.tool.start(1)      // syncEnabled is false in this fixture
        eventually("sending") { a.tool.ui.value.seq >= 2 }
        assertTrue(a.tool.ui.value.running)
        a.tool.stop()
    }

    @Test fun `the transport cannot be changed while a ping runs`() {
        val fake = FakeSettings()
        val a = User(0, fake.storeFor(0), scope)
        a.tool.start(1)
        eventually("sending") { a.tool.ui.value.seq >= 1 }
        a.tool.setTransport(PingTransport.SYNC)
        assertEquals(PingTransport.GLOBAL, a.tool.ui.value.transport)
        a.tool.stop()
    }

    @Test fun `listening in the background holds the service, sees pings, and lets go`() {
        val fake = FakeSettings()
        val a = User(0, fake.storeFor(0), scope)
        val b = User(10, fake.storeFor(10), scope)
        b.onScreen = false
        b.tool.setBackgroundListen(true)       // the Tool tab is NOT on screen
        assertEquals(listOf(true), b.listenAlive.toList())
        assertTrue(b.tool.ui.value.listening)
        a.tool.start(1)
        eventually("B logged it while in the background") { b.tool.logState.value.entries.isNotEmpty() }
        assertEquals("app in background", b.tool.logState.value.entries.first { it.kind == PingEntry.Kind.RECEIVED }.receiverState)
        b.tool.setBackgroundListen(false)
        assertEquals(listOf(true, false), b.listenAlive.toList())
        a.tool.stop()
    }

    @Test fun `listening switches itself off after its time limit`() {
        val fake = FakeSettings()
        val b = User(10, fake.storeFor(10), scope, maxListenMs = 400L)
        b.tool.setBackgroundListen(true)
        eventually("listening ended") { !b.tool.ui.value.listening }
        assertEquals(listOf(true, false), b.listenAlive.toList())
        assertTrue(b.tool.ui.value.listenNote!!.startsWith("Stopped listening"))
    }

    @Test fun `an Android refusal of the service turns listening off with a note`() {
        val fake = FakeSettings()
        val b = User(10, fake.storeFor(10), scope)
        b.tool.setBackgroundListen(true)
        b.tool.listenRefused()
        assertEquals(false, b.tool.ui.value.listening)
        assertTrue(b.tool.ui.value.listenNote!!.contains("refused"))
    }
}
