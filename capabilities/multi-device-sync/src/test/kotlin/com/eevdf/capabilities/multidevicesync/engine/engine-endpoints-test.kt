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

/** The `engine/` messages over the real network with the real manifest. */
class EngineEndpointsTest {
    private val root = Files.createTempDirectory("engine-bus").toFile()
    private val copies = File(root, "copies").apply { mkdirs() }
    private var time = 1_700_000_000_000L
    private var full = false
    private val db = JdbcSyncDb(File(root, "live.db").absolutePath).apply { exec("CREATE TABLE notes(id TEXT NOT NULL PRIMARY KEY, name TEXT NOT NULL)"); exec("CREATE TABLE tasks(id TEXT NOT NULL PRIMARY KEY, name TEXT NOT NULL)") }
    private val engine = SyncEngine(db, "aaaa") { time }.apply { init() }
    private val net = CoreRouter(Supervisor(), BusLog(), AccessRules.fromManifests(listOf(MultiDeviceSyncManifest)))
    private val desk = EngineEndpoints(net, { engine }, { db }, { time }, copies, { if (full) throw java.io.IOException("disk full") else it.writeText("copy") }, { path, work -> work(JdbcSyncDb(path)) })
        .apply { serve() }
    private val line = EngineLine(net)

    @After fun tearDown() { root.deleteRecursively() }

    @Test fun `a file that is no backup is refused with the reason, again and again`() = runBlocking {
        val other = JdbcSyncDb(File(root, "other.db").absolutePath).apply { exec("CREATE TABLE songs(id TEXT)") }
        repeat(10) {
            assertEquals("This file does not contain Scheduler data", runCatching { line.restore(File(root, "other.db").path, true) }.exceptionOrNull()?.message)
        }
        line.join()                                        // the engine still answers
        assertTrue(engine.isBootstrapped)
        other.conn.close()
    }

    @Test fun `only the five newest safety copies are kept, and a full disk is no reason to stop`() = runBlocking {
        repeat(7) { time += 60_000; assertTrue(line.safetyCopy("before-join")!!.endsWith("-before-join.db")) }
        assertEquals(5, desk.safetyCopies().size)
        full = true
        assertNull(line.safetyCopy("before-restore"))
        assertEquals(5, desk.safetyCopies().size)
    }

    @Test fun `tasks stop and start taking part`() = runBlocking {
        line.join()
        line.pauseTasks()
        assertTrue(engine.tasksPaused)
        assertTrue("tasks" in line.startTasks())
        assertFalse(engine.tasksPaused)
    }
}
