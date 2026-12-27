package com.eevdf.capabilities.multidevicesync

import com.eevdf.kernel.network.Address
import com.eevdf.kernel.network.CoreRouter
import com.eevdf.kernel.network.EndpointHandler
import com.eevdf.kernel.network.Fields
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * What the `engine/` folder answers on the packet network (7.79.4): the big, rare things that are done to the database. Flat [Fields]
 * both ways. Registered by [EngineSwitch]. The coordinator asks while it holds the one sync lock; nothing here takes that lock.
 */
internal class EngineEndpoints(
    private val net: CoreRouter,
    private val engine: () -> SyncEngine,
    private val db: () -> SyncDb,
    private val now: () -> Long,
    private val copies: File,
    /** Writes a whole, consistent copy of the live database to a file. */
    private val copyTo: (File) -> Unit,
    /** Opens the backup at a path, hands it over and closes it. */
    private val withBackup: (String, (SyncDb) -> Fields) -> Fields,
) {
    fun serve() {
        // {reason} → {name}
        net.serve(COPY_CREATE, FILE, EndpointHandler<Fields, Fields> { f ->
            val reason = f.string("reason")
            answerOrError {
                val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date(now()))
                val target = File(copies, "$stamp-$reason.db")
                copyTo(target)
                safetyCopies().drop(KEEP_SAFETY_COPIES).forEach { it.delete() }
                Fields.of("name" to target.name)
            }
        })
        // {} → {}
        net.serve(JOIN_START, FILE, EndpointHandler<Fields, Fields> { _ -> answerOrError { engine().bootstrap(); Fields.EMPTY } })
        // {} → {repaired}
        net.serve(RUNS_APPLY, FILE, EndpointHandler<Fields, Fields> { _ ->
            answerOrError {
                // The second: both phones may have credited the same expired run.
                Fields.of("repaired" to TaskRunInvariants.enforceSingleRunningTask(db()) + TaskRunInvariants.dedupeRecentRuns(db(), now() - DEDUPE_WINDOW_MS))
            }
        })
        // {path, replace} → {added, updated, removed, tables, skipped}
        net.serve(ROWS_APPLY, FILE, EndpointHandler<Fields, Fields> { f ->
            val path = f.string("path")
            val mode = if (f.boolean("replace")) SyncEngine.RestoreMode.REPLACE else SyncEngine.RestoreMode.MERGE
            answerOrError {
                withBackup(path) { source ->
                    require(SyncSchema.describe(source, "tasks") != null) { "This file does not contain Scheduler data" }
                    val r = DeviceTables.restoreAll(engine(), db(), source, mode, now())
                    Fields.of(
                        "added" to r.added, "updated" to r.updated, "removed" to r.removed,
                        "tables" to r.tablesRestored.joinToString(","), "skipped" to r.tablesSkipped.joinToString(),
                    )
                }
            }
        })
        // {} → {tables}
        net.serve(TASKS_START, FILE, EndpointHandler<Fields, Fields> { _ -> answerOrError { Fields.of("tables" to engine().resumeTasks().joinToString(",")) } })
        // {} → {}
        net.serve(TASKS_PAUSE, FILE, EndpointHandler<Fields, Fields> { _ -> answerOrError { engine().tasksPaused = true; Fields.EMPTY } })
    }

    /** Newest first. */
    fun safetyCopies(): List<File> = copies.listFiles { f -> f.name.endsWith(".db") }?.sortedByDescending { it.name } ?: emptyList()

    private companion object {
        const val FILE = "engine-endpoints.kt"
        const val KEEP_SAFETY_COPIES = 5
        /** How far back to look for a run credited on both phones. */
        const val DEDUPE_WINDOW_MS = 48L * 60L * 60L * 1000L
        val COPY_CREATE = Address("multi-device-sync", "engine", "copy.create")
        val JOIN_START = Address("multi-device-sync", "engine", "join.start")
        val RUNS_APPLY = Address("multi-device-sync", "engine", "runs.apply")
        val ROWS_APPLY = Address("multi-device-sync", "engine", "backup-rows.apply")
        val TASKS_START = Address("multi-device-sync", "engine", "tasks.start")
        val TASKS_PAUSE = Address("multi-device-sync", "engine", "tasks.pause")
    }
}
