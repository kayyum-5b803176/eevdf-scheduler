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
        val db = JdbcSyncDb(File(root, "$name.db").absolutePath).apply { exec("CREATE TABLE tasks(id TEXT NOT NULL PRIMARY KEY, name TEXT NOT NULL)") }
        val engine = SyncEngine(db, name) { time }.apply { init(); bootstrap() }
        val log = BusLog()
        val net = CoreRouter(Supervisor(), log, AccessRules.fromManifests(listOf(MultiDeviceSyncManifest)))
        val desk = FolderEndpoints(net, { card.takeIf { there } }, { "no card" }, { name }, { engine }, { time }, { "test" }, { name }).apply { serve() }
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
}
