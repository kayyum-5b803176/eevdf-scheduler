package com.eevdf.capabilities.shutdown

import java.io.File
import java.io.IOException

/**
 * Is the app shut down? One small file holds the answer, with the moment it was shut down: readable before anything of the app exists,
 * outside the database and the settings, so no sync, backup or restore ever touches it. Only for this app, in this Android user.
 *
 * [dataDir] is the app's own data folder; `no_backup` in it is the one Android leaves out of its backups.
 */
class ShutdownSwitch(dataDir: File) {
    private val file = File(File(dataDir, FOLDER), NAME)

    fun isDown(): Boolean = file.exists()

    /** When it was shut down; null when it is not, or when the file cannot be read. */
    fun sinceMs(): Long? = try { file.readText().toLongOrNull() } catch (_: IOException) { null }

    /** False when it could not be saved; then the app is not shut down. */
    fun down(nowMs: Long): Boolean = try {
        file.parentFile?.mkdirs()
        file.outputStream().use { it.write("$nowMs".toByteArray()); it.fd.sync() }
        true
    } catch (_: IOException) {
        // A half-made file would shut the app down after all.
        file.delete()
        false
    }

    /** False when it is still shut down. */
    fun up(): Boolean = file.delete() || !file.exists()

    internal companion object {
        const val FOLDER = "no_backup"
        const val NAME = "shutdown"
    }
}
