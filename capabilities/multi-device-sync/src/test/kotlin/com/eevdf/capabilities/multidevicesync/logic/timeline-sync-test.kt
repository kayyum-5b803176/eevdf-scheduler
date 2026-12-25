package com.eevdf.capabilities.multidevicesync.logic

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Test

/** 7.73.0: presses and starting totals travel; calculated runs and totals never do. */
class TimelineSyncTest {

    private var time = 1_700_000_000_000L
    private val old = listOf("CREATE TABLE tasks(id TEXT NOT NULL PRIMARY KEY, name TEXT NOT NULL, totalRunTime INTEGER NOT NULL DEFAULT 0, runCount INTEGER NOT NULL DEFAULT 0)")
    private val update = listOf(
        "CREATE TABLE presses(id TEXT NOT NULL PRIMARY KEY, at INTEGER NOT NULL, action TEXT NOT NULL)",
        "CREATE TABLE total_base(beginId TEXT NOT NULL, taskId TEXT NOT NULL, seconds INTEGER NOT NULL, runs INTEGER NOT NULL, PRIMARY KEY(beginId, taskId))",
        "CREATE TABLE timeline_run(id TEXT NOT NULL PRIMARY KEY, taskId TEXT NOT NULL)",
    )
    private fun db() = JdbcSyncDb(File.createTempFile("timeline", ".db").path)
    private fun JdbcSyncDb.text(sql: String) = queryRows(sql).joinToString("|") { it.values.joinToString(",") }

    @Test fun `what was saved at the update, before sync woke up, still reaches the other device`() {
        val shared = Files.createTempDirectory("timeline").toFile()
        class User(val name: String, val db: JdbcSyncDb) {
            var engine = SyncEngine(db, name, { time }).also { it.init() }
            fun sync(first: Boolean = false) { time += 2_000; if (first) engine.bootstrap()
                val s = SyncSession(engine, SyncFolder(shared, name), { time }, "test", name); if (first) s.cycle(SyncSession.JoinChoice.KEEP_MINE) else s.cycle() }
        }
        val a = User("A", db().apply { old.forEach { exec(it) }; exec("INSERT INTO tasks VALUES('t','T',50,5)") }); a.sync(true)
        val b = User("B", db().apply { old.forEach { exec(it) } }); b.sync(true); a.sync()
        assertEquals("t,T,0,0", b.db.text("SELECT * FROM tasks"))   // totals are not sent
        b.db.exec("UPDATE tasks SET totalRunTime = 50, runCount = 5")

        for (u in listOf(a, b)) update.forEach { u.db.exec(it) }
        a.db.exec("INSERT INTO presses VALUES('a:1',1000,'BEGIN')"); a.db.exec("INSERT INTO total_base VALUES('a:1','t',50,5)")
        a.db.exec("INSERT INTO timeline_run VALUES('a:2','t')"); a.db.exec("UPDATE tasks SET name = 'New', totalRunTime = 60, runCount = 6")
        for (u in listOf(a, b)) u.engine = SyncEngine(u.db, u.name, { time }).also { it.init() }
        repeat(2) { a.sync(); b.sync() }
        a.db.exec("INSERT INTO presses VALUES('a:3',2000,'START')"); a.sync(); b.sync()

        assertEquals("a:1|a:3", b.db.text("SELECT id FROM presses ORDER BY id"))
        assertEquals("a:1,t,50,5", b.db.text("SELECT * FROM total_base"))
        assertEquals("", b.db.text("SELECT * FROM timeline_run"))
        assertEquals("t,New,50,5", b.db.text("SELECT * FROM tasks"))   // the new name came, its own total stayed
    }

    @Test fun `a row saved in a known table while the app updates reaches the other device, also when it was left behind before`() {
        val shared = Files.createTempDirectory("timeline").toFile()
        fun engine(db: JdbcSyncDb, name: String) = SyncEngine(db, name, { time }).also { it.init() }
        fun cycle(e: SyncEngine, name: String) { time += 2_000; SyncSession(e, SyncFolder(shared, name), { time }, "test", name).cycle(SyncSession.JoinChoice.GROUP_ONLY) }
        val a = db(); val b = db()
        for (d in listOf(a, b)) (old + update).forEach { d.exec(it) }
        var ea = engine(a, "A"); var eb = engine(b, "B")
        ea.bootstrap(); cycle(ea, "A"); eb.bootstrap(); cycle(eb, "B"); cycle(ea, "A")

        // The update: a new column, then the app saves a press before sync starts.
        for (d in listOf(a, b)) d.exec("ALTER TABLE presses ADD COLUMN door TEXT NOT NULL DEFAULT ''")
        a.exec("INSERT INTO presses(id, at, action) VALUES('a:27', 1000, 'BEGIN')")
        b.exec("INSERT INTO presses(id, at, action) VALUES('b:45', 2000, 'BEGIN')")
        ea = engine(a, "A"); eb = engine(b, "B")
        repeat(2) { cycle(ea, "A"); cycle(eb, "B") }
        assertEquals("a:27|b:45", a.text("SELECT id FROM presses ORDER BY id"))
        assertEquals("a:27|b:45", b.text("SELECT id FROM presses ORDER BY id"))
        assertEquals(0L, ea.countUnannounced())
    }

    @Test fun `restoring brings the totals back, from an old backup and from a new one`() {
        fun live() = db().apply { (old + update).forEach { exec(it) }; exec("INSERT INTO tasks VALUES('t','T',90,9)")
            exec("INSERT INTO presses VALUES('a:1',1000,'BEGIN')"); exec("INSERT INTO total_base VALUES('a:1','t',50,5)"); exec("INSERT INTO timeline_run VALUES('a:2','t')") }
        fun restore(live: JdbcSyncDb, backup: JdbcSyncDb, mode: SyncEngine.RestoreMode) =
            DeviceTables.restoreAll(SyncEngine(live, "me", { 1L }).also { it.init() }, live, backup, mode, 1L)
        val before = db().apply { old.forEach { exec(it) }; exec("INSERT INTO tasks VALUES('t','T',40,4),('m','M',7,1)") }

        val replaced = live().also { restore(it, before, SyncEngine.RestoreMode.REPLACE) }
        assertEquals("m,7,1|t,40,4", replaced.text("SELECT id,totalRunTime,runCount FROM tasks ORDER BY id"))
        assertEquals("0,0,0", replaced.text("SELECT (SELECT COUNT(*) FROM presses WHERE action='BEGIN'),(SELECT COUNT(*) FROM total_base),(SELECT COUNT(*) FROM timeline_run)"))

        val added = live().also { restore(it, before, SyncEngine.RestoreMode.MERGE) }
        assertEquals("m,7,1|t,90,9", added.text("SELECT id,totalRunTime,runCount FROM tasks ORDER BY id"))
        assertEquals("1", added.text("SELECT COUNT(*) FROM timeline_run"))

        val fresh = db().apply { (old + update).forEach { exec(it) } }.also { restore(it, live(), SyncEngine.RestoreMode.REPLACE) }
        assertEquals("t,90,9", fresh.text("SELECT id,totalRunTime,runCount FROM tasks"))
        assertEquals("1,1,1", fresh.text("SELECT (SELECT COUNT(*) FROM presses),(SELECT COUNT(*) FROM total_base),(SELECT COUNT(*) FROM timeline_run)"))
    }
}
