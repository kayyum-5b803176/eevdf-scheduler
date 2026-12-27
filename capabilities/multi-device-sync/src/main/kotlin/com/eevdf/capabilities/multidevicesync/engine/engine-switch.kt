package com.eevdf.capabilities.multidevicesync

import android.content.Context
import com.eevdf.capabilities.taskstorage.TaskDatabase
import com.eevdf.kernel.network.CoreRouter
import java.io.File

/**
 * The switch of the `engine/` folder (7.79.4): the ONLY file of this folder that the coordinator may use. The big work arrives as local
 * packets (see [EngineEndpoints]). Quick looks at the state stay plain functions. [live] is for `folder/` alone: a sync hands the engine
 * thousands of lines inside one database transaction, which cannot be cut into packets.
 *
 * It holds the one engine, so it is made once per coordinator and is not an `object`.
 */
internal class EngineSwitch(
    context: Context,
    net: CoreRouter,
    private val me: () -> String,
    private val now: () -> Long,
    private val tasksPaused: () -> Boolean,
    /** Makes the shared tables that are not the app's own, before the engine looks at the schema, so they are synced like any table. */
    private val prepare: (SyncDb) -> Unit,
) {
    private val appContext = context.applicationContext
    @Volatile private var engine: SyncEngine? = null
    private val desk = EngineEndpoints(
        net, { started() }, { db() }, now, File(appContext.filesDir, "safety-copies"),
        copyTo = { room().copyTo(it) }, withBackup = { path, work -> FileSyncDb(path).use { work(it) } },
    )

    init { desk.serve() }

    private fun room() = RoomSyncDb(TaskDatabase.getDatabase(appContext))
    fun db(): SyncDb = room()

    /** Ready to sync; the first time it looks at the database's tables. Call only while holding the sync lock. */
    fun start() { started() }

    private fun started(): SyncEngine = engine ?: run {
        prepare(db())
        SyncEngine(db(), me(), now).also {
            it.tasksPaused = tasksPaused()
            it.init()
            engine = it
        }
    }

    /** The engine once it has started; for `folder/` only. */
    fun live(): SyncEngine? = engine

    /** Has this member's data been noted for sharing? */
    fun hasJoined(): Boolean = engine?.isBootstrapped == true

    /** As [hasJoined], and the group has been told what only this member had. */
    fun isMember(): Boolean = engine?.let { it.isBootstrapped && it.isAnnounced } == true

    fun hasPendingChanges(): Boolean = engine?.hasPendingLocalChanges() == true
    fun outboxSize(): Long = engine?.outboxSize() ?: 0L
    fun hasTasks(): Boolean = (db().queryLong("SELECT EXISTS(SELECT 1 FROM tasks)") ?: 0L) != 0L
    fun safetyCopies(): List<File> = desk.safetyCopies()

    companion object {
        /** The folder's name, which is also the switch's name in addresses and in the manifest. */
        const val FOLDER = "engine"
    }
}
