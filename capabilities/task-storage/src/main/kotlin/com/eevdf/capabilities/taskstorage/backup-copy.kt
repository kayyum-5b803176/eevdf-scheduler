package com.eevdf.capabilities.taskstorage

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import com.eevdf.kernel.network.Address
import com.eevdf.kernel.network.CoreRouter
import com.eevdf.kernel.network.EndpointHandler
import com.eevdf.kernel.network.Fields
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Serves `task-storage/backup-copy.create` (7.70.2): one consistent copy of the live database, opened and checked before it is handed over.
 * The live file is never read directly, so a write in the middle of a backup cannot tear it. A failure is the caller's answer, never
 * hidden. The caller deletes the file.
 */
class BackupCopyResponder(private val appContext: Context, net: CoreRouter) {

    init {
        net.serve(COPY, "backup-copy.kt", EndpointHandler<Unit, Fields> { withContext(Dispatchers.IO) { copy() } })
    }

    private fun copy(): Fields {
        val target = File(appContext.cacheDir, "backup-copy.db")
        check(!target.exists() || target.delete()) { "the last copy could not be removed" }
        TaskDatabase.getDatabase(appContext).openHelper.writableDatabase
            .execSQL("VACUUM INTO '" + target.absolutePath.replace("'", "''") + "'")
        try {
            val flags = SQLiteDatabase.OPEN_READONLY or SQLiteDatabase.NO_LOCALIZED_COLLATORS
            val tasks = SQLiteDatabase.openDatabase(target.path, null, flags).use { db ->
                val health = db.rawQuery("PRAGMA integrity_check", null).use { if (it.moveToFirst()) it.getString(0) else "no answer" }
                check(health == "ok") { "the copy is damaged: $health" }
                db.rawQuery("SELECT COUNT(*) FROM tasks", null).use { it.moveToFirst(); it.getLong(0) }
            }
            return Fields.of("path" to target.absolutePath, "tasks" to tasks)
        } catch (e: Exception) {
            target.delete()
            throw e
        }
    }

    private companion object {
        val COPY = Address("task-storage", "backup-copy.create")
    }
}
