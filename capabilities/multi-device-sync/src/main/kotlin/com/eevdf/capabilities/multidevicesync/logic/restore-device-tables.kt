package com.eevdf.capabilities.multidevicesync.logic

/**
 * The parts of a backup that sync never shares, and that a restore therefore used to drop without a word (7.70.2): scheduled wakes,
 * their return stack, the call switch's mode, and each task's own number. Pure SQL over [SyncDb]; same transaction as the rest.
 */
internal object DeviceTables {

    /** The whole restore, all or nothing. */
    fun restoreAll(engine: SyncEngine, db: SyncDb, source: SyncDb, mode: SyncEngine.RestoreMode, nowMs: Long): SyncEngine.RestoreResult =
        db.transaction {
            val result = engine.restoreFrom(source, mode, TaskRunInvariants::neutraliseRestoredRow)
            TaskRunInvariants.enforceSingleRunningTask(db)
            restore(source, db, mode == SyncEngine.RestoreMode.REPLACE, nowMs, result)
            result
        }

    fun restore(source: SyncDb, db: SyncDb, replace: Boolean, nowMs: Long, result: SyncEngine.RestoreResult) {
        val tasks = db.queryRows("SELECT id FROM tasks").map { it["id"].toString() }.toHashSet()
        copy(source, db, "task_wake", replace, result, { it["taskId"].toString() in tasks }) { calm(it, nowMs) }
        // The return stack only means something together with the wakes it came with.
        if (replace) copy(source, db, "wake_return", true, result, { it["wakeTaskId"].toString() in tasks && it["returnTaskId"].toString() in tasks }) { it }
        copy(source, db, "call_switch_mode", replace, result, { true }) { it }
        restoreNumbers(source, db, replace)
    }

    /** A wake whose time has passed, or whose card was up, comes back switched off with its profile kept: a restore never rings for the past. */
    private fun calm(row: Map<String, Any?>, nowMs: Long): Map<String, Any?> {
        val target = (row["targetEpochMs"] as? Number)?.toLong() ?: 0L
        return if (row["phase"] == "ARMED" && target > nowMs) row else row + mapOf("phase" to "IDLE", "targetEpochMs" to 0L)
    }

    private fun copy(
        source: SyncDb, db: SyncDb, table: String, replace: Boolean, result: SyncEngine.RestoreResult,
        keep: (Map<String, Any?>) -> Boolean, change: (Map<String, Any?>) -> Map<String, Any?>,
    ) {
        val from = SyncSchema.describe(source, table) ?: return          // a backup from before the table existed
        val to = SyncSchema.describe(db, table) ?: return
        // Only the return stack numbers its own rows; the call mode is always row 1 and must stay it.
        val columns = (if (table == "wake_return") to.insertColumns else to.columnNames).filter { from.column(it) != null }
        if (columns.isEmpty()) return
        var changed = 0
        if (replace) {
            changed += (db.queryLong("SELECT COUNT(*) FROM ${qi(table)}") ?: 0L).toInt()
            db.exec("DELETE FROM ${qi(table)}")
        }
        val sql = "INSERT OR IGNORE INTO ${qi(table)}(${columns.joinToString { qi(it) }}) VALUES(${columns.joinToString { "?" }})"
        val before = db.queryLong("SELECT COUNT(*) FROM ${qi(table)}") ?: 0L
        for (row in source.queryRows("SELECT * FROM ${qi(table)}")) {
            if (keep(row)) change(row).let { r -> db.exec(sql, columns.map { r[it] }) }
        }
        val added = ((db.queryLong("SELECT COUNT(*) FROM ${qi(table)}") ?: 0L) - before).toInt()
        result.added += added
        if (added + changed > 0) result.tablesRestored.add(table)
    }

    /** Replace: every task gets its number back. Add missing: only a task that has none yet, and only if nobody took the number. */
    private fun restoreNumbers(source: SyncDb, db: SyncDb, replace: Boolean) {
        if (SyncSchema.describe(source, "tasks")?.column("identity") == null || SyncSchema.describe(db, "tasks")?.column("identity") == null) return
        val current = db.queryRows("SELECT id, identity FROM tasks").associate { it["id"].toString() to it["identity"]?.toString().orEmpty() }
        val taken = current.values.filter(::isNumbered).toHashSet()
        for (row in source.queryRows("SELECT id, identity FROM tasks")) {
            val id = row["id"].toString()
            val wanted = row["identity"]?.toString().orEmpty()
            val now = current[id] ?: continue
            if (!isNumbered(wanted) || wanted == now) continue
            if (!replace && (isNumbered(now) || !taken.add(wanted))) continue
            db.exec("UPDATE tasks SET identity = ? WHERE id = ?", listOf(wanted, id))
        }
    }

    private fun isNumbered(identity: String) = identity.substringAfter(':', "").trim().toIntOrNull() != null
}
