package com.eevdf.capabilities.multidevicesync.logic

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * The multiuser ping: what a receiver logs (pure rules), how the log is kept, and a ping going from one real
 * member to another through the real sync engine and folder. Only Android is absent.
 */
class PingSyncTest {

    private lateinit var root: File
    private var time = 1_700_000_000_000L
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val members = ArrayList<Member>()

    @Before fun setUp() { root = Files.createTempDirectory("eevdf-ping-test").toFile() }

    @After fun tearDown() {
        scope.cancel()
        members.forEach { runCatching { it.db.conn.close() } }
        root.deleteRecursively()
    }

    private fun tick(ms: Long = 2_000L) { time += ms }

    // ── Pure rules ────────────────────────────────────────────────────────────

    private fun row(member: String, seq: Long, sentAt: Long, running: Boolean = true, phone: String? = "p1") =
        PingRow(member, "name-$member", phone, seq, sentAt, running)

    private fun process(log: PingLog, rows: List<PingRow>, now: Long, me: String = "me", phone: String? = "p1") =
        PingReceiver.process(rows, me, phone, now, "app open", log).also { log.add(it) }

    @Test fun `a ping from the same phone is logged with its delay`() {
        val log = PingLog(MemoryPingLogStore())
        val e = process(log, listOf(row("u0", 1, sentAt = 1_000)), now = 2_200).single()
        assertEquals(PingEntry.Kind.RECEIVED, e.kind)
        assertEquals(1L, e.seq)
        assertEquals(1_200L, e.delayMs)
        assertEquals("app open", e.receiverState)
    }

    @Test fun `a ping from another phone has no delay, the clocks may differ`() {
        val log = PingLog(MemoryPingLogStore())
        val e = process(log, listOf(row("u0", 1, sentAt = 1_000, phone = "other")), now = 2_200).single()
        assertEquals(-1L, e.delayMs)
        val unknown = process(PingLog(MemoryPingLogStore()), listOf(row("u0", 1, 1_000, phone = null)), now = 2_200).single()
        assertEquals(-1L, unknown.delayMs)
    }

    @Test fun `my own row is never logged`() {
        val log = PingLog(MemoryPingLogStore())
        assertTrue(process(log, listOf(row("me", 1, 1_000)), now = 2_000).isEmpty())
    }

    @Test fun `the same row is not logged twice`() {
        val log = PingLog(MemoryPingLogStore())
        process(log, listOf(row("u0", 1, 1_000)), now = 2_000)
        assertTrue(process(log, listOf(row("u0", 1, 1_000)), now = 3_000).isEmpty())
        assertEquals(1, log.all().size)
    }

    @Test fun `a skipped number is reported once as missed`() {
        val log = PingLog(MemoryPingLogStore())
        process(log, listOf(row("u0", 9, 1_000)), now = 1_500)
        val out = process(log, listOf(row("u0", 12, 4_000)), now = 4_300)
        assertEquals(listOf(PingEntry.Kind.MISSED, PingEntry.Kind.RECEIVED), out.map { it.kind })
        assertEquals(10L, out[0].seq)
        assertEquals(11L, out[0].seqTo)
        assertEquals("newest first in the log", PingEntry.Kind.RECEIVED, log.all().first().kind)
    }

    @Test fun `a lower number means the sender started over, not that pings were missed`() {
        val log = PingLog(MemoryPingLogStore())
        process(log, listOf(row("u0", 50, 1_000)), now = 1_100)
        val out = process(log, listOf(row("u0", 1, 9_000)), now = 9_100)
        assertEquals(listOf(PingEntry.Kind.RECEIVED), out.map { it.kind })
    }

    @Test fun `a stop is logged only for a sender that was seen running`() {
        val log = PingLog(MemoryPingLogStore())
        assertTrue("an old stopped row is not news", process(log, listOf(row("u0", 5, 1_000, running = false)), now = 2_000).isEmpty())
        process(log, listOf(row("u1", 1, 1_000)), now = 1_100)
        val out = process(log, listOf(row("u1", 1, 6_000, running = false)), now = 6_100)
        assertEquals(PingEntry.Kind.STOPPED, out.single().kind)
    }

    @Test fun `clearing the log does not bring old rows back`() {
        val store = MemoryPingLogStore()
        val log = PingLog(store)
        process(log, listOf(row("u0", 1, 1_000)), now = 1_100)
        log.clear(now = 5_000)
        assertTrue(log.all().isEmpty())
        assertTrue("the stale row is older than the clear", process(log, listOf(row("u0", 1, 1_000)), now = 6_000).isEmpty())
        assertTrue("even after a restart", process(PingLog(store), listOf(row("u0", 1, 1_000)), now = 7_000).isEmpty())
        assertEquals("a new ping after the clear is logged", 1, process(log, listOf(row("u0", 2, 8_000)), now = 8_100).size)
    }

    @Test fun `the log is capped, newest kept`() {
        val log = PingLog(MemoryPingLogStore(), capacity = 200)
        for (i in 1L..260L) process(log, listOf(row("u0", i, i * 1_000)), now = i * 1_000 + 100)
        assertEquals(200, log.all().size)
        assertEquals(260L, log.all().first().seq)
        assertEquals(61L, log.all().last().seq)
    }

    @Test fun `the log survives a restart and a tab in a name`() {
        val store = MemoryPingLogStore()
        val log = PingLog(store)
        val tabbed = PingRow("u0", "Pixel\t· user 0\n", "p1", 3, 1_000, true)
        process(log, listOf(tabbed), now = 1_200)
        val reloaded = PingLog(store).all()
        assertEquals(1, reloaded.size)
        assertEquals(3L, reloaded.single().seq)
        assertEquals("Pixel · user 0 ", reloaded.single().senderName)
    }

    @Test fun `a damaged log line is skipped, not fatal`() {
        val store = MemoryPingLogStore()
        store.lines = listOf("garbage", "RECEIVED\tnot-a-number")
        assertTrue(PingLog(store).all().isEmpty())
    }

    // ── Through the real sync engine ──────────────────────────────────────────

    private inner class Member(val name: String, folder: File, val phone: String, push: (Member) -> Boolean = { true }) {
        val db = JdbcSyncDb(File(root, "$name.db").absolutePath)
        val lock = Mutex()
        val engine: SyncEngine
        val session: SyncSession
        val ping: PingTool
        val store = MemoryPingLogStore()
        /** Every keep-alive request the ping made: true = hold the service, false = let go. */
        val keepAlive = java.util.concurrent.CopyOnWriteArrayList<Boolean>()
        @Volatile var onScreen = true

        init {
            db.exec("CREATE TABLE tasks(id TEXT NOT NULL PRIMARY KEY, name TEXT NOT NULL)")
            SharedState(db).ensure()                      // as the coordinator does, before the engine looks
            engine = SyncEngine(db, name, { time }); engine.init()
            session = SyncSession(engine, SyncFolder(folder, name), { time }, "test", "user-$name")
            ping = PingTool(
                clock = { System.currentTimeMillis() }, scope = scope, lock = lock,
                syncEnabled = { true }, database = { db },
                memberId = { name }, memberName = { "user-$name" }, phoneId = { phone },
                push = { if (!push(this)) false else { lock.withLock { session.pushOnly() }; true } },
                appOnScreen = { onScreen }, store = store, maxRunMs = 2_500L,
                keepAlive = { keepAlive.add(it) },
                failureReason = { "disk gone" }, maxFailuresInRow = 2,
            )
        }

        fun join() { tick(); runBlocking { lock.withLock { engine.bootstrap(); session.cycle() } } }
        fun sync() { tick(); runBlocking { lock.withLock { session.cycle() } } }
        fun merged() = runBlocking { ping.afterMerge() }
    }

    private fun member(name: String, folder: File, phone: String = "phone1", push: (Member) -> Boolean = { true }) =
        Member(name, folder, phone, push).also { members.add(it) }

    private fun eventually(what: String, check: () -> Boolean) {
        val until = System.currentTimeMillis() + 8_000
        while (System.currentTimeMillis() < until) { if (check()) return; Thread.sleep(20) }
        throw AssertionError("timed out waiting for: $what")
    }

    @Test fun `a ping started in one user shows in the log of another user, and its stop too`() {
        val sd = File(root, "sd").apply { mkdirs() }
        val a = member("A", sd); a.join()
        val b = member("B", sd); b.join()

        a.ping.start(1)
        eventually("A sent two pings") { a.ping.ui.value.seq >= 2 }
        b.sync(); b.merged()

        val received = b.ping.logState.value.entries.filter { it.kind == PingEntry.Kind.RECEIVED }
        assertTrue("B logged a ping from A", received.isNotEmpty())
        assertEquals("user-A", received.first().senderName)
        assertTrue("same phone: the delay is measured", received.first().delayMs >= 0L)
        assertEquals("app open", received.first().receiverState)
        assertEquals("the sender card is there", "user-A", b.ping.logState.value.senders.single().name)
        assertTrue(a.ping.logState.value.entries.isEmpty()) // A never logs itself

        b.onScreen = false
        a.ping.stop()
        eventually("A stopped") { !a.ping.ui.value.running }
        eventually("the stop row is written") { PingState(a.db).own("A")?.running == false }
        b.sync(); b.merged()
        val top = b.ping.logState.value.entries.first()
        assertEquals(PingEntry.Kind.STOPPED, top.kind)
        assertEquals("app in background", top.receiverState)
        assertEquals(false, b.ping.logState.value.senders.single().running)
    }

    @Test fun `numbers keep counting when a ping is started again`() {
        val sd = File(root, "sd").apply { mkdirs() }
        val a = member("A", sd); a.join()
        a.ping.start(1)
        eventually("first run sent") { a.ping.ui.value.seq >= 1 }
        a.ping.stop()
        eventually("stopped") { !a.ping.ui.value.running }
        val before = PingState(a.db).own("A")!!.seq
        a.ping.start(1)
        eventually("second run sent") { a.ping.ui.value.seq > before }
        a.ping.stop()
        assertTrue(before >= 1L)
    }

    @Test fun `a ping stops by itself after its time limit and says so`() {
        val sd = File(root, "sd").apply { mkdirs() }
        val a = member("A", sd); a.join()
        a.ping.start(1)
        eventually("auto-stop") { !a.ping.ui.value.running && a.ping.ui.value.note != null }
        assertTrue(a.ping.ui.value.note!!.startsWith("Stopped after"))
        assertEquals("the others are told it ended", false, PingState(a.db).own("A")!!.running)
    }

    @Test fun `a ping stops and says so when the folder cannot be written`() {
        val sd = File(root, "sd").apply { mkdirs() }
        val a = member("A", sd, push = { false }); a.join()
        a.ping.start(1)
        eventually("stopped for the folder") { !a.ping.ui.value.running && a.ping.ui.value.note != null }
        val note = a.ping.ui.value.note!!
        assertTrue(note, note.startsWith("Stopped — Write #2 failed") && note.contains("disk gone"))
    }

    @Test fun `one failed write is noted and retried, not fatal`() {
        val sd = File(root, "sd").apply { mkdirs() }
        var calls = 0
        val a = member("A", sd, push = { calls++ != 0 }); a.join()   // only the first push fails
        a.ping.start(1)
        eventually("a later write succeeded") { a.ping.ui.value.seq >= 2 && a.ping.ui.value.note?.contains("failed earlier") == true }
        assertTrue("still running", a.ping.ui.value.running)
        a.ping.stop()
    }

    @Test fun `a stop right after a start leaves it stopped`() {
        val sd = File(root, "sd").apply { mkdirs() }
        val a = member("A", sd); a.join()
        repeat(20) {
            a.ping.start(5)
            a.ping.stop()
            eventually("stopped, whatever the timing") { !a.ping.ui.value.running }
        }
    }

    @Test fun `a run holds the keep-alive claim while it lasts and lets go however it ends`() {
        val sd = File(root, "sd").apply { mkdirs() }
        val a = member("A", sd); a.join()
        a.ping.start(1)
        eventually("sending") { a.ping.ui.value.seq >= 1 }
        assertEquals("held while running", listOf(true), a.keepAlive.toList())
        a.ping.stop()
        eventually("released after Stop") { a.keepAlive.toList() == listOf(true, false) }

        a.ping.start(1)                                   // this one ends by itself (time limit)
        eventually("released after the time limit") { a.keepAlive.toList() == listOf(true, false, true, false) }

        repeat(10) { a.ping.start(5); a.ping.stop() }     // Stop before the loop has begun
        eventually("every claim was released") {
            !a.ping.ui.value.running && a.keepAlive.count { it } == a.keepAlive.count { !it }
        }
    }

    @Test fun `a second start while running does nothing`() {
        val sd = File(root, "sd").apply { mkdirs() }
        val a = member("A", sd); a.join()
        a.ping.start(5)
        a.ping.start(1)
        assertEquals("the first interval stays", 5, a.ping.ui.value.intervalSec)
        eventually("the first ping went out") { a.ping.ui.value.seq >= 1 }
        a.ping.stop()
        eventually("stopped") { !a.ping.ui.value.running }
        assertNull(a.ping.ui.value.note)
        assertNotNull(PingState(a.db).own("A"))
    }
}
