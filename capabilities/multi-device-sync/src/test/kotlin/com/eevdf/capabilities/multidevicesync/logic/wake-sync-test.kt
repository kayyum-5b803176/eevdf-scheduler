package com.eevdf.capabilities.multidevicesync.logic

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Test

/** 7.78.0: one wake on all devices; where each device is with it (`phase`) stays its own. */
class WakeSyncTest {

    private var time = 1_700_000_000_000L
    private val shared = Files.createTempDirectory("wake").toFile()
    private val tasks = "CREATE TABLE tasks(id TEXT NOT NULL PRIMARY KEY, name TEXT NOT NULL)"
    private val wakes = "CREATE TABLE task_wake(taskId TEXT NOT NULL PRIMARY KEY, profile TEXT NOT NULL, mode TEXT NOT NULL, targetEpochMs INTEGER NOT NULL, phase TEXT NOT NULL)"

    private inner class Device(val name: String) {
        val db = JdbcSyncDb(File.createTempFile("wake", ".db").path).apply { exec(tasks) }
        var engine = start()
        fun start() = SyncEngine(db, name, { time }).also { it.init() }
        fun sync() { time += 2_000; SyncSession(engine, SyncFolder(shared, name), { time }, "test", name).cycle(SyncSession.JoinChoice.GROUP_ONLY) }
        fun wakes() = db.queryRows("SELECT * FROM task_wake ORDER BY taskId").joinToString("|") { it.values.joinToString(",") }
        fun run(sql: String) { Thread.sleep(3); db.exec(sql) }
    }

    /** Two devices that already sync their tasks; then the update makes wakes shared, with [a] and [b] saved before it. */
    private fun updated(a: String, b: String): Pair<Device, Device> {
        time = System.currentTimeMillis()
        val x = Device("A"); val y = Device("B")
        x.engine.bootstrap(); x.sync(); y.engine.bootstrap(); y.sync(); x.sync()
        for ((d, row) in listOf(x to a, y to b)) { d.db.exec(wakes); if (row.isNotEmpty()) d.db.exec("INSERT INTO task_wake VALUES$row"); d.engine = d.start() }
        return x to y
    }
    private fun both(x: Device, y: Device) = repeat(3) { x.sync(); y.sync() }

    @Test fun `a wake set before the update reaches the other device, and an old switched off row there does not switch it off`() {
        val (x, y) = updated("('t','ALARM','ALARM',5000,'ARMED')", "('t','CUSTOM','TIMER',0,'IDLE')")
        both(x, y)
        assertEquals("t,ALARM,ALARM,5000,ARMED", x.wakes())
        assertEquals("5000", y.db.queryRows("SELECT targetEpochMs FROM task_wake").first().values.first().toString())
    }

    @Test fun `set, move and answer travel, and the phase never does`() {
        val (x, y) = updated("", "")
        x.run("INSERT INTO task_wake VALUES('t','ALARM','ALARM',5000,'ARMED')"); both(x, y)
        assertEquals("t,ALARM,ALARM,5000,", y.wakes())                              // new here: task-wake sets the alarm
        y.run("UPDATE task_wake SET phase = 'ARMED'"); y.run("UPDATE task_wake SET phase = 'CARD'"); both(x, y)
        assertEquals("t,ALARM,ALARM,5000,ARMED", x.wakes())                         // the card there is not a card here
        x.run("UPDATE task_wake SET targetEpochMs = 9000"); both(x, y)
        assertEquals("t,ALARM,ALARM,9000,CARD", y.wakes())
        y.run("UPDATE task_wake SET phase = 'IDLE', targetEpochMs = 0"); both(x, y)
        assertEquals("t,ALARM,ALARM,0,ARMED", x.wakes())                            // answered there: closed here
    }

    @Test fun `apart, a new time and a new profile both stay, and of two times the later choice wins`() {
        val (x, y) = updated("", "")
        x.run("INSERT INTO task_wake VALUES('t','ALARM','ALARM',5000,'ARMED')"); both(x, y)
        x.run("UPDATE task_wake SET profile = 'CUSTOM'"); y.run("UPDATE task_wake SET targetEpochMs = 7000"); both(x, y)
        assertEquals("t,CUSTOM,ALARM,7000,ARMED", x.wakes()); assertEquals("t,CUSTOM,ALARM,7000,", y.wakes())
        x.run("UPDATE task_wake SET targetEpochMs = 0"); y.run("UPDATE task_wake SET targetEpochMs = 8000"); both(x, y)
        assertEquals("t,CUSTOM,ALARM,8000,ARMED", x.wakes())
    }

    @Test fun `add missing from a backup never brings a wake of the past`() {
        val (x, _) = updated("", "")
        val backup = JdbcSyncDb(File.createTempFile("wake", ".db").path).apply {
            exec(tasks); exec(wakes); exec("INSERT INTO tasks VALUES('p','P'),('f','F')")
            exec("INSERT INTO task_wake VALUES('p','ALARM','ALARM',500,'ARMED'),('f','ALARM','ALARM',5000,'ARMED')")
        }
        DeviceTables.restoreAll(x.engine, x.db, backup, SyncEngine.RestoreMode.MERGE, 1000L)
        assertEquals("f,ALARM,ALARM,5000,ARMED|p,ALARM,ALARM,0,IDLE", x.wakes())
    }
}
