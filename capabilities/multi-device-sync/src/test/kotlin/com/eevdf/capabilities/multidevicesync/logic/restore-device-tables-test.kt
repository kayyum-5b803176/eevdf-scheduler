package com.eevdf.capabilities.multidevicesync.logic

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RestoreDeviceTablesTest {

    private fun db(vararg sql: String) = JdbcSyncDb(File.createTempFile("dev", ".db").path).apply {
        exec("CREATE TABLE tasks(id TEXT NOT NULL PRIMARY KEY, name TEXT NOT NULL, identity TEXT NOT NULL DEFAULT '')")
        exec("CREATE TABLE task_wake(taskId TEXT NOT NULL PRIMARY KEY, profile TEXT NOT NULL, mode TEXT NOT NULL, targetEpochMs INTEGER NOT NULL, phase TEXT NOT NULL)")
        exec("CREATE TABLE wake_return(id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, wakeTaskId TEXT NOT NULL, returnTaskId TEXT NOT NULL, createdAt INTEGER NOT NULL)")
        exec("CREATE TABLE call_switch_mode(id INTEGER NOT NULL PRIMARY KEY, enabled INTEGER NOT NULL)")
        sql.forEach { exec(it) }
    }

    private fun backup() = db(
        "INSERT INTO tasks VALUES('a','A','process:101'),('b','B','user:102'),('c','C','process:103')",
        "INSERT INTO task_wake VALUES('a','ALARM','ALARM',5000,'ARMED'),('b','CUSTOM','ALARM',500,'ARMED'),('c','DEFAULT','TIMER',9000,'CARD')",
        "INSERT INTO wake_return(wakeTaskId,returnTaskId,createdAt) VALUES('a','b',1)",
        "INSERT INTO call_switch_mode VALUES(1,0)",
    )

    private fun engine(db: SyncDb) = SyncEngine(db, "me", { 1000L }).also { it.init() }
    private fun JdbcSyncDb.text(sql: String) = queryRows(sql).joinToString("|") { it.values.joinToString(",") }

    @Test fun `replace brings back wakes, call mode and task numbers, and nothing rings for the past`() {
        val live = db(
            "INSERT INTO tasks VALUES('a','old','undefined:150'),('x','gone','user:101')",
            "INSERT INTO task_wake VALUES('a','DEFAULT','ALARM',7777,'ARMED'),('x','DEFAULT','ALARM',7777,'ARMED')",
        )
        val r = DeviceTables.restoreAll(engine(live), live, backup(), SyncEngine.RestoreMode.REPLACE, 1000L)
        assertEquals("a,process:101|b,user:102|c,process:103", live.text("SELECT id, identity FROM tasks ORDER BY id"))
        assertEquals("a,ALARM,5000,ARMED|b,CUSTOM,0,IDLE|c,DEFAULT,0,IDLE", live.text("SELECT taskId, profile, targetEpochMs, phase FROM task_wake ORDER BY taskId"))
        assertEquals("a,b", live.text("SELECT wakeTaskId, returnTaskId FROM wake_return"))
        assertEquals("0", live.text("SELECT enabled FROM call_switch_mode"))
        assertTrue("task_wake" in r.tablesRestored)
    }

    @Test fun `add missing keeps every wake, mode and number that is here`() {
        val live = db(
            "INSERT INTO tasks VALUES('a','mine','undefined:150'),('y','mine too','user:102')",
            "INSERT INTO task_wake VALUES('a','DEFAULT','ALARM',7777,'ARMED')",
            "INSERT INTO call_switch_mode VALUES(1,1)",
        )
        DeviceTables.restoreAll(engine(live), live, backup(), SyncEngine.RestoreMode.MERGE, 1000L)
        // b's number is taken by y, so b stays unnumbered and the app gives it a fresh one.
        assertEquals("a,undefined:150|b,|c,process:103|y,user:102", live.text("SELECT id, identity FROM tasks ORDER BY id"))
        assertEquals("a,7777|b,0|c,0", live.text("SELECT taskId, targetEpochMs FROM task_wake ORDER BY taskId"))
        assertEquals("1", live.text("SELECT enabled FROM call_switch_mode"))
    }

    @Test fun `a failure changes nothing, and a backup without the tables is fine`() {
        val live = db("INSERT INTO tasks VALUES('a','mine','user:101')", "CREATE TRIGGER stop BEFORE INSERT ON call_switch_mode BEGIN SELECT RAISE(ABORT,'no'); END")
        // OR IGNORE does not swallow RAISE(ABORT): the whole restore must roll back.
        val failed = try { DeviceTables.restoreAll(engine(live), live, backup(), SyncEngine.RestoreMode.REPLACE, 1000L); false } catch (e: Exception) { true }
        assertTrue(failed)
        assertEquals("a,mine,user:101", live.text("SELECT * FROM tasks"))
        val old = JdbcSyncDb(File.createTempFile("old", ".db").path).apply {
            exec("CREATE TABLE tasks(id TEXT NOT NULL PRIMARY KEY, name TEXT NOT NULL)"); exec("INSERT INTO tasks VALUES('z','Z')")
        }
        val fresh = db()
        DeviceTables.restoreAll(engine(fresh), fresh, old, SyncEngine.RestoreMode.MERGE, 1000L)
        assertEquals("z", fresh.text("SELECT id FROM tasks"))
    }
}
