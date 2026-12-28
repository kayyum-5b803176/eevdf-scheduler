package com.eevdf.capabilities.multidevicesync

import com.eevdf.kernel.eventbus.BusLog
import com.eevdf.kernel.network.AccessRules
import com.eevdf.kernel.network.CoreRouter
import com.eevdf.kernel.supervisor.Supervisor
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The `folder/` messages over the real network with the real manifest: two profiles that share one folder. */
class FolderEndpointsTest {
    private val root = Files.createTempDirectory("folder-bus").toFile()
    private val card = File(root, "card").apply { mkdirs() }
    private var time = 1_700_000_000_000L

    private inner class Profile(val name: String) {
        var there = true
        var own = false
        val db = JdbcSyncDb(File(root, "$name.db").absolutePath).apply { exec("CREATE TABLE tasks(id TEXT NOT NULL PRIMARY KEY, name TEXT NOT NULL)") }
        val engine = SyncEngine(db, name) { time }.apply { init(); bootstrap() }
        val log = BusLog()
        val net = CoreRouter(Supervisor(), log, AccessRules.fromManifests(listOf(MultiDeviceSyncManifest)))
        val desk = FolderEndpoints(net, { if (own) File(root, "in-$name") else card.takeIf { there } }, { "no card" }, { card.takeIf { there } }, { File(root, "in-$name").apply { mkdirs() } }, name.length, { name }, { engine }, { time }, { "test" }, { name }).apply { serve() }
        val line = FolderLine(net)
        fun names() = db.queryRows("SELECT name FROM tasks ORDER BY name").map { it["name"] }
        fun add(id: String) = db.exec("INSERT INTO tasks(id, name) VALUES('$id', 'task $id')")
    }

    @After fun tearDown() { root.deleteRecursively() }

    @Test fun `a full sync and a write carry changes to the other profile`() = runBlocking {
        val a = Profile("aaaa"); val b = Profile("bbbb")
        a.add("1")
        assertTrue(a.line.round(keepMine = true).long("lines") > 0)
        time += 1000
        val got = b.line.round(keepMine = true)
        assertEquals(1L, got.long("applied"))
        assertEquals("tasks", got.string("tables"))
        a.add("2"); time += 1000
        val (lines, bytes) = a.line.write()
        assertTrue(lines > 0 && bytes > 0)
        assertTrue(b.desk.changed())
        b.line.round(keepMine = true)
        assertFalse(b.desk.changed())
        assertEquals(listOf("task 1", "task 2"), b.names())
    }

    @Test fun `a missing card is an answer with a reason and works again afterwards`() = runBlocking {
        val a = Profile("aaaa")
        a.there = false
        repeat(20) { assertEquals("no card", runCatching { a.line.write() }.exceptionOrNull()?.message) }
        assertEquals("no card", runCatching { a.line.round(true) }.exceptionOrNull()?.message)
        assertNull(a.line.devices())
        a.there = true
        a.add("1")
        assertTrue(a.line.round(true).long("lines") > 0)
    }

    @Test fun `the chosen devices are shared by the profiles and keep what was learned`() = runBlocking {
        val a = Profile("aaaa"); val b = Profile("bbbb")
        a.line.setBluetooth(true, mapOf("AA:1" to "Pixel", "AA:2" to "Tab"))
        a.line.learned("aa:1", "device1")
        b.line.setKeepAlive(true)
        a.line.setBluetooth(true, mapOf("AA:1" to "Pixel", "AA:3" to "Old phone"))
        val seen = b.line.devices()!!
        assertEquals(a.line.devices(), seen)
        assertTrue(seen.bluetooth && seen.keepAlive)
        assertEquals(listOf(SyncDevices.Peer("AA:1", "Pixel", "device1"), SyncDevices.Peer("AA:3", "Old phone", null)), seen.peers)
        a.line.setBluetooth(false, null)
        assertEquals(2, b.line.devices()!!.peers.size)
        assertFalse(b.line.devices()!!.bluetooth)
        a.line.setBluetooth(true, emptyMap())
        assertTrue(b.line.devices()!!.peers.isEmpty())
    }

    @Test fun `waiting is true until another device is known to have the changes`() = runBlocking {
        val a = Profile("aaaa")
        a.add("1"); a.line.round(true)
        assertFalse(a.line.devices(withWaiting = true)!!.waiting)      // no other device chosen: the folder is enough
        a.line.setBluetooth(true, mapOf("AA:1" to "Pixel"))
        assertTrue(a.line.devices(withWaiting = true)!!.waiting)
        Confirmation.note(a.engine, a.desk.folder()!!.inventory())
        assertFalse(a.line.devices(withWaiting = true)!!.waiting)
        a.add("2")
        assertTrue(a.line.devices(withWaiting = true)!!.waiting)
    }

    @Test fun `over into the app and back to the card, and nothing is read twice or lost`() = runBlocking {
        val a = Profile("aaaa"); val b = Profile("bbbbb")
        suspend fun Profile.sync() { time += 1000; val r = line.round(keepMine = true); assertEquals(0L, r.long("gaps")); assertEquals(0L, r.long("damagedLines")) }
        suspend fun Profile.over(to: Boolean) { line.move(own = to, fresh = false); own = to }
        a.add("1"); a.sync(); b.sync(); b.add("2"); b.sync(); a.sync()
        val phone = a.line.devices()!!.id
        a.over(true)
        assertEquals(phone + "u4", a.line.devices()!!.id); assertEquals(phone, a.line.devices()!!.phone)
        a.add("3"); a.sync(); a.add("4"); a.line.write(); b.add("5"); b.sync()
        assertEquals(listOf("task 1", "task 2", "task 5"), b.names())   // not on the card any more
        a.over(false); a.sync(); b.sync()
        val all = listOf("1", "2", "3", "4", "5").map { "task $it" }
        assertEquals(all, a.names()); assertEquals(all, b.names())
        // Written on the card without a full sync, so its note still says that it lives in the app: over again, and on without a gap.
        a.over(true); a.sync(); a.over(false); a.add("6"); a.line.write(); a.over(true); a.add("7"); a.sync(); a.over(false); a.sync(); b.sync()
        assertEquals(all + listOf("task 6", "task 7"), b.names())
        // Without the card: refused, or started afresh; then the others get everything again.
        a.there = false
        assertEquals("no card", runCatching { a.over(true) }.exceptionOrNull()?.message)
        a.line.move(own = true, fresh = true); a.own = true; a.add("8"); a.sync()
        a.there = true; a.over(false); a.sync(); b.sync()
        assertEquals(b.names(), a.names()); assertTrue("task 8" in b.names())
    }
}
