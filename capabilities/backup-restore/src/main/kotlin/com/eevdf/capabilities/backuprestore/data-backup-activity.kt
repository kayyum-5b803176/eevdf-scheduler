package com.eevdf.capabilities.backuprestore

import android.content.Intent
import android.net.Uri
import androidx.activity.result.contract.ActivityResultContracts
import com.eevdf.kernel.eventbus.BackupRestoreRequest
import com.eevdf.kernel.eventbus.BackupRestoreResult
import com.eevdf.kernel.eventbus.EventBus
import com.eevdf.kernel.eventbus.RestoreMode
import com.eevdf.kernel.eventbus.Topics
import com.eevdf.kernel.network.Address
import com.eevdf.kernel.network.CoreRouter
import com.eevdf.kernel.network.Fields
import com.eevdf.kernel.network.Node
import com.eevdf.kernel.network.Reply
import androidx.appcompat.app.AlertDialog
import androidx.lifecycle.lifecycleScope
import com.eevdf.capabilities.designsystem.entities.SkeletonIcon
import com.eevdf.capabilities.designsystem.screens.ScreenActivity
import com.eevdf.capabilities.designsystem.screens.ScreenHandle
import com.eevdf.capabilities.designsystem.screens.StatusHandle
import com.eevdf.capabilities.backuprestore.logic.BackupManager
import com.eevdf.capabilities.navigationroutes.FileManagerRoute
import com.eevdf.capabilities.taskstorage.TaskDao
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject
import java.io.BufferedInputStream
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import dagger.hilt.android.AndroidEntryPoint

/**
 * Data & Backup (`assets/screens/backup.screen.yaml`): three cards — Export Database, Import Database, Safety copies. Each has one
 * button; the card's line says what it is doing or how it ended in a few words, and anything longer (a failure, the restore
 * report) is shown in a dialog. While one of them runs, all three buttons are dimmed.
 */
@AndroidEntryPoint
class DataBackupActivity : ScreenActivity() {

    @Inject lateinit var bus: EventBus

    @Inject lateinit var taskDao: TaskDao

    @Inject lateinit var net: CoreRouter

    override val screenName = "backup"

    private lateinit var exportCard: StatusHandle
    private lateinit var importCard: StatusHandle
    private lateinit var safetyCard: StatusHandle

    /** The card whose work is running, so the restore answer (which arrives on the bus) lands on the right one. */
    private var active: StatusHandle? = null

    /** Settings from the backup being restored, applied only after the data restore succeeds. */
    private var pendingSettingsJson: String? = null
    private var pendingReplace = false

    // Export and import use the app's own file manager, never the system file dialogs; each remembers its own folder.
    private val exportLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val path = result.takeIf { it.resultCode == RESULT_OK }?.data?.getStringExtra(FileManagerRoute.EXTRA_RESULT_PATH)
        if (path != null) performExport(Uri.fromFile(File(path)))
    }

    private val importLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val path = result.takeIf { it.resultCode == RESULT_OK }?.data?.getStringExtra(FileManagerRoute.EXTRA_RESULT_PATH)
        if (path != null) confirmImport(Uri.fromFile(File(path)))
    }

    override fun onScreen(screen: ScreenHandle) {
        exportCard = screen.status("export")
        importCard = screen.status("import")
        safetyCard = screen.status("safety")
        exportCard.state = "ready"
        importCard.state = "ready"
        exportCard.onClick(SkeletonIcon.EXPORT) { launchExport() }
        importCard.onClick { launchImport() }
        safetyCard.onClick { showSafetyCopies() }

        // The restore itself is carried out elsewhere; this is how the result
        // comes back. The handler only hops to the main thread and returns.
        bus.subscribe(Topics.BACKUP_RESTORE_FINISHED, CAPABILITY_ID) { result ->
            runOnUiThread { onRestoreFinished(result) }
        }
    }

    override fun onResume() {
        super.onResume()
        refreshSafetyCount()
    }

    override fun onDestroy() {
        bus.unsubscribeAll(CAPABILITY_ID)
        super.onDestroy()
    }

    // ── Export ────────────────────────────────────────────────────────────────
    private fun launchExport() {
        val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(Date())
        exportLauncher.launch(
            FileManagerRoute.intent(
                this, FileManagerRoute.ACTION_EXPORT, FileManagerRoute.MODE_SAVE_FILE,
                title = "Export backup",
                suggestedName = "eevdf_backup_$timestamp.zip",
            )
        )
    }

    private fun performExport(uri: Uri) {
        begin(exportCard, "exporting…")
        lifecycleScope.launch {
            var copy: File? = null
            try {
                val port = net.port(Node(CAPABILITY_ID, "data-backup-activity.kt"))
                // 1. The timer's owner pauses, and answers once that run is saved, so the backup holds it.
                bus.publish(Topics.BACKUP_EXPORT_REQUESTED, Unit, CAPABILITY_ID)
                val settled = port.call<Unit, Unit>(TIMER_SETTLED, Unit, SETTLE_MS)
                check(settled is Reply.Ok<*>) { "The running timer could not be saved first ($settled)" }
                // 2. task-storage makes one consistent copy of the database and checks it.
                val answer = port.call<Unit, Fields>(DATABASE_COPY, Unit, COPY_MS)
                val made = (answer as? Reply.Ok<Fields>)?.value ?: error("The database could not be copied ($answer)")
                val database = File(made.string("path")).also { copy = it }
                val tasks = withContext(Dispatchers.IO) { taskDao.getAllTasksForBackup() }
                val tasksJson = BackupManager.exportTasksJson(tasks)
                val settingsJson = withContext(Dispatchers.IO) { SettingsBackup.exportJson(applicationContext) }
                val manifestJson = BackupManager.manifestJson(tasks.size)

                // 3. Write everything into one .zip container, then read it back.
                withContext(Dispatchers.IO) {
                    contentResolver.openOutputStream(uri, "wt")?.use { out ->
                        ZipOutputStream(out).use { zos ->
                            zos.putNextEntry(ZipEntry(ENTRY_DB))
                            database.inputStream().use { it.copyTo(zos) }
                            zos.closeEntry()
                            for ((name, text) in listOf(ENTRY_TASKS to tasksJson, ENTRY_SETTINGS to settingsJson, ENTRY_MANIFEST to manifestJson)) {
                                zos.putNextEntry(ZipEntry(name))
                                zos.write(text.toByteArray(Charsets.UTF_8))
                                zos.closeEntry()
                            }
                        }
                    } ?: error("Could not open output stream")
                    val written = contentResolver.openInputStream(uri) ?: error("The backup could not be read back")
                    BackupCheck.verify(
                        written, ENTRY_DB, BackupCheck.crcOf(database.inputStream()),
                        setOf(ENTRY_DB, ENTRY_TASKS, ENTRY_SETTINGS, ENTRY_MANIFEST),
                    )
                }
                end(exportCard, "exported ${tasks.size} tasks + settings")
            } catch (e: Exception) {
                end(exportCard, "export failed", "Export failed", "Do not rely on this backup file. ${e.message}")
            } finally {
                copy?.delete()
            }
        }
    }

    // ── Restore ───────────────────────────────────────────────────────────────
    //
    // v6.38.0: a restore no longer overwrites the database file and kills the
    // process. This screen's whole job is now the backup FILE: unpack its
    // database to a private temporary file and publish
    // `backup.restore-requested`. The merge into the live database is done
    // by the capability that owns the merge engine (multi-device-sync), which
    // answers with `backup.restore-finished`. Consequences:
    //
    //  - a backup from ANY app version restores (rows are matched by table
    //    and column name, never by file format);
    //  - a restore cannot collide with a sync — they share one lock;
    //  - nothing is closed, nothing restarts, a running timer keeps running
    //    unless the restore itself changes that task.

    private fun launchImport() {
        importLauncher.launch(
            FileManagerRoute.intent(
                this, FileManagerRoute.ACTION_IMPORT, FileManagerRoute.MODE_PICK_FILE,
                title = "Import backup",
                extensions = listOf("zip", "db"),
            )
        )
    }

    private fun confirmImport(uri: Uri) = chooseRestoreMode { mode ->
        startRestore(importCard, mode) { unpackBackup(uri) }
    }

    /** Asks how to restore; "replace" needs a second, explicit confirmation. */
    private fun chooseRestoreMode(onChosen: (RestoreMode) -> Unit) {
        AlertDialog.Builder(this)
            .setTitle("Restore Backup")
            .setMessage(
                "ADD MISSING — brings back anything in the backup that is not here now. " +
                    "Nothing you currently have is changed or removed.\n\n" +
                    "REPLACE — makes your tasks and history exactly equal to the backup, and restores " +
                    "its settings. Anything newer than the backup is removed. If sync is on, this " +
                    "reaches every other user too.\n\n" +
                    "A safety copy of the current data is kept first either way."
            )
            .setPositiveButton("Add missing") { _, _ -> onChosen(RestoreMode.MERGE) }
            .setNeutralButton("Replace") { _, _ ->
                AlertDialog.Builder(this)
                    .setTitle("Replace everything?")
                    .setMessage("Tasks and history that are not in the backup will be removed, for every synced user.")
                    .setPositiveButton("Replace") { _, _ -> onChosen(RestoreMode.REPLACE) }
                    .setNegativeButton("Cancel", null)
                    .show()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    /** What [unpackBackup] / a safety copy yields: a private database file, and settings if the backup had any. */
    private class Unpacked(val database: File, val settingsJson: String?)

    private fun startRestore(card: StatusHandle, mode: RestoreMode, prepare: () -> Unpacked) {
        begin(card, "reading backup…")
        lifecycleScope.launch {
            try {
                val unpacked = withContext(Dispatchers.IO) { prepare() }
                // Replace makes the settings equal to the backup; Add missing only adds those never set here.
                pendingSettingsJson = unpacked.settingsJson
                pendingReplace = mode == RestoreMode.REPLACE
                active?.state = "restoring…"
                bus.publish(
                    Topics.BACKUP_RESTORE_REQUESTED,
                    BackupRestoreRequest(unpacked.database.absolutePath, mode),
                    CAPABILITY_ID,
                )
                // The answer arrives on Topics.BACKUP_RESTORE_FINISHED — see onRestoreFinished.
            } catch (e: Exception) {
                pendingSettingsJson = null
                end(card, "restore failed", "Restore failed", "Nothing was changed: ${e.message}")
            }
        }
    }

    private fun onRestoreFinished(result: BackupRestoreResult) {
        val settingsJson = pendingSettingsJson
        pendingSettingsJson = null
        var message = result.message
        if (result.ok && settingsJson != null) {
            try {
                SettingsBackup.importJson(applicationContext, settingsJson, pendingReplace)
                message += "\nSettings restored — close and reopen the app to see all of them."
            } catch (e: Exception) {
                message += "\nSettings could not be restored: ${e.message}"
            }
        }
        end(active ?: importCard, if (result.ok) "restored" else "restore failed", if (result.ok) "Restore complete" else "Restore failed", message)
        refreshSafetyCount()
    }

    /**
     * Copies the backup's database into this app's cache as a standalone
     * file. Streams it (the old code read the whole backup into memory), and
     * accepts both containers: the .zip made by Export, and a legacy raw .db.
     */
    private fun unpackBackup(uri: Uri): Unpacked {
        val target = File(cacheDir, "restore-${System.currentTimeMillis()}.db")
        var settingsJson: String? = null
        var foundDatabase = false
        val input = contentResolver.openInputStream(uri) ?: error("Could not open the selected file")
        BufferedInputStream(input).use { stream ->
            stream.mark(8)
            val magic = ByteArray(4)
            val read = stream.read(magic)
            stream.reset()
            if (read == 4 && isZip(magic)) {
                ZipInputStream(stream).use { zis ->
                    var entry = zis.nextEntry
                    while (entry != null) {
                        when (entry.name) {
                            ENTRY_DB -> { target.outputStream().use { zis.copyTo(it) }; foundDatabase = true }
                            ENTRY_SETTINGS -> settingsJson = zis.readBytes().toString(Charsets.UTF_8)
                        }
                        zis.closeEntry()
                        entry = zis.nextEntry
                    }
                }
            } else {
                target.outputStream().use { stream.copyTo(it) }
                foundDatabase = true
            }
        }
        if (!foundDatabase) {
            target.delete()
            error("This file does not contain a database")
        }
        return Unpacked(target, settingsJson)
    }

    // ── Safety copies ─────────────────────────────────────────────────────────

    /**
     * Lists the automatic safety copies (taken before every restore and
     * before first joining a sync group) and restores the chosen one. The
     * list is asked for over the bus; this screen does not know where they
     * are kept.
     */
    private fun showSafetyCopies() {
        lifecycleScope.launch {
            val paths = bus.request(Topics.SAFETY_COPIES_REQUESTED, Unit, CAPABILITY_ID).orEmpty()
            if (paths.isEmpty()) {
                showResult("Safety copies", "No safety copies yet. One is made automatically before each restore.")
                return@launch
            }
            val labels = paths.map { File(it).name.removeSuffix(".db") }.toTypedArray()
            AlertDialog.Builder(this@DataBackupActivity)
                .setTitle("Safety copies (newest first)")
                .setItems(labels) { _, which ->
                    val chosen = File(paths[which])
                    chooseRestoreMode { mode ->
                        startRestore(safetyCard, mode) {
                            // Restore from a copy of the copy: the temporary
                            // file handed over is deleted when the restore ends.
                            val temp = File(cacheDir, "restore-${System.currentTimeMillis()}.db")
                            chosen.copyTo(temp, overwrite = true)
                            Unpacked(temp, null)
                        }
                    }
                }
                .setNegativeButton("Cancel", null)
                .show()
        }
    }

    /** ZIP local-file-header magic: 'P','K',0x03,0x04. Legacy backups are raw SQLite. */
    private fun isZip(bytes: ByteArray): Boolean =
        bytes.size >= 4 && bytes[0] == 0x50.toByte() && bytes[1] == 0x4B.toByte() &&
            bytes[2] == 0x03.toByte() && bytes[3] == 0x04.toByte()

    // ── Helpers ───────────────────────────────────────────────────────────────

    /** Starts [card]'s work: its line says [message] and all three buttons are dimmed. */
    private fun begin(card: StatusHandle, message: String) {
        active = card
        card.state = message
        setButtons(false)
    }

    /**
     * Ends [card]'s work: its line says [state]; [title] and [detail] (when given) are shown in a dialog, since a failure or a
     * report does not fit one line.
     */
    private fun end(card: StatusHandle, state: String, title: String? = null, detail: String? = null) {
        card.state = state
        active = null
        setButtons(true)
        if (title != null) showResult(title, detail ?: "")
    }

    private fun setButtons(enabled: Boolean) {
        exportCard.enabled = enabled
        importCard.enabled = enabled
        safetyCard.enabled = enabled
    }

    private fun showResult(title: String, message: String) {
        AlertDialog.Builder(this).setTitle(title).setMessage(message).setPositiveButton("OK", null).show()
    }

    /** The Safety copies card's line: how many are kept. */
    private fun refreshSafetyCount() {
        lifecycleScope.launch {
            val count = bus.request(Topics.SAFETY_COPIES_REQUESTED, Unit, CAPABILITY_ID)?.size ?: 0
            safetyCard.state = if (count == 0) "none saved" else "$count saved"
        }
    }

    private companion object {
        const val CAPABILITY_ID = "backup-restore"
        val TIMER_SETTLED = Address("task-list-screen", "backup.wait")
        val DATABASE_COPY = Address("task-storage", "backup-copy.create")
        const val SETTLE_MS = 60_000L
        const val COPY_MS = 120_000L
        const val ENTRY_DB = "database.db"
        const val ENTRY_TASKS = "tasks.json"
        const val ENTRY_SETTINGS = "settings.json"
        const val ENTRY_MANIFEST = "manifest.json"
    }
}
