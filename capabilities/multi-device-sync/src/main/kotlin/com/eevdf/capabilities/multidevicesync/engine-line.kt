package com.eevdf.capabilities.multidevicesync

import com.eevdf.kernel.network.Address
import com.eevdf.kernel.network.CoreRouter
import com.eevdf.kernel.network.Fields
import com.eevdf.kernel.network.Node

/**
 * The asking side of the `engine/` messages (7.79.4): what the coordinator wants done with the database. Ask only while holding the sync
 * lock. Each throws with the reason when it could not be done. The answering side is `engine/engine-endpoints.kt`.
 */
internal class EngineLine(net: CoreRouter) {
    private val port = net.port(Node("multi-device-sync", LogicSwitch.FOLDER, "engine-line.kt"))

    /** Copies the whole database aside; the copy's name, or null when it could not be made (never a reason to stop). */
    suspend fun safetyCopy(reason: String): String? =
        try { port.askLocal(COPY_CREATE, Fields.of("reason" to reason), LOCAL_LONG_MS).string("name") } catch (_: IllegalStateException) { null }

    /** The first time in a group: every row here is noted as "here, not shared yet". */
    suspend fun join() { port.askLocal(JOIN_START, Fields.EMPTY, LOCAL_LONG_MS) }

    /** After a merge: one running task, and no run credited twice. How many were put right. */
    suspend fun repairRuns(): Int = port.askLocal(RUNS_APPLY, Fields.EMPTY, LOCAL_WRITE_MS).long("repaired").toInt()

    /** Merges the backup at [path], all or nothing: `added`, `updated`, `removed`, `tables`, `skipped`. */
    suspend fun restore(path: String, replace: Boolean): Fields = port.askLocal(BACKUP_APPLY, Fields.of("path" to path, "replace" to replace), LOCAL_LONG_MS)

    /** Tasks take part again: own changes are stamped, the parked ones merged. The tables that may have changed. */
    suspend fun startTasks(): List<String> = port.askLocal(TASKS_START, Fields.EMPTY, LOCAL_LONG_MS).string("tables").split(',').filter { it.isNotEmpty() }
    suspend fun pauseTasks() { port.askLocal(TASKS_PAUSE, Fields.EMPTY, LOCAL_WRITE_MS) }

    private companion object {
        val COPY_CREATE = Address("multi-device-sync", "engine", "copy.create")
        val JOIN_START = Address("multi-device-sync", "engine", "join.start")
        val RUNS_APPLY = Address("multi-device-sync", "engine", "runs.apply")
        val BACKUP_APPLY = Address("multi-device-sync", "engine", "backup.apply")
        val TASKS_START = Address("multi-device-sync", "engine", "tasks.start")
        val TASKS_PAUSE = Address("multi-device-sync", "engine", "tasks.pause")
    }
}
