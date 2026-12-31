package com.eevdf.capabilities.multidevicesync

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Test

/** 7.97.0: the moves of a VRT travel; the VRT itself is worked out on every device. */
class VrtSyncTest {

    private val tasks = listOf(
        "CREATE TABLE tasks(id TEXT NOT NULL PRIMARY KEY, name TEXT NOT NULL, vruntime REAL NOT NULL DEFAULT 0)",
        "CREATE TABLE task_memberships(id TEXT NOT NULL PRIMARY KEY, taskId TEXT NOT NULL, vruntime REAL NOT NULL DEFAULT 0)",
    )
    private val moves = "CREATE TABLE vrt_move(id TEXT NOT NULL PRIMARY KEY, place TEXT NOT NULL, shift REAL NOT NULL)"
    private fun db(vararg sql: String) = JdbcSyncDb(File.createTempFile("vrt", ".db").path).apply { (tasks + sql).forEach { exec(it) } }
    private fun JdbcSyncDb.text(sql: String) = queryRows(sql).joinToString("|") { it.values.joinToString(",") }

    @Test fun `the VRT is not sent, the moves are`() {
        val d = db(moves)
        assertEquals(false, SyncSchema.describe(d, "tasks")!!.syncs("vruntime"))
        assertEquals(false, SyncSchema.describe(d, "task_memberships")!!.syncs("vruntime"))
        assertEquals(true, SyncSchema.discoverTables(d).any { it.name == "vrt_move" && it.syncs("shift") })
    }

    @Test fun `an old backup brings its VRTs, a new one its moves`() {
        fun live() = db(moves, "INSERT INTO tasks VALUES('t','T',9.0)", "INSERT INTO vrt_move VALUES('begin:t','t',9.0)")
        fun restore(live: JdbcSyncDb, backup: JdbcSyncDb, mode: SyncEngine.RestoreMode) =
            DeviceTables.restoreAll(SyncEngine(live, "me", { 1L }).also { it.init() }, live, backup, mode, 1L)
        val before = db("INSERT INTO tasks VALUES('t','T',4.0),('m','M',7.0)", "INSERT INTO task_memberships VALUES('h','t',3.0)")

        val replaced = live().also { restore(it, before, SyncEngine.RestoreMode.REPLACE) }
        assertEquals("m,7.0|t,4.0", replaced.text("SELECT id,vruntime FROM tasks ORDER BY id"))
        assertEquals("h,3.0", replaced.text("SELECT id,vruntime FROM task_memberships"))
        assertEquals("0", replaced.text("SELECT COUNT(*) FROM vrt_move"))

        val added = live().also { restore(it, before, SyncEngine.RestoreMode.MERGE) }
        assertEquals("m,7.0|t,9.0", added.text("SELECT id,vruntime FROM tasks ORDER BY id"))
        assertEquals("1", added.text("SELECT COUNT(*) FROM vrt_move"))

        val fresh = db(moves).also { restore(it, live(), SyncEngine.RestoreMode.REPLACE) }
        assertEquals("begin:t,t,9.0", fresh.text("SELECT * FROM vrt_move"))
    }
}
