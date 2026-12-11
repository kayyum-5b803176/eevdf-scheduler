package com.eevdf.capabilities.filemanager

import java.io.BufferedOutputStream
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

// Everything the file manager does to files, as plain java.io — no Android, so all of it is unit-tested on the JVM.
//
// Long operations (copy, move, zip, unzip) take a [JobControl] to be cancelled, a [ProgressSink] to report bytes, and
// a [ConflictResolver] that is asked — on the worker thread, and may block while the user decides — when a target
// already exists. None of them throws for a file that cannot be handled: it is listed in [OpResult.failed] and the
// job goes on with the rest.

/** What to do when the target of a copy / move / extract already exists. */
enum class Choice { REPLACE, SKIP, KEEP_BOTH, CANCEL }

/** The answer to one conflict. [applyToAll] makes it the answer to every later conflict of the same job. */
data class Resolution(val choice: Choice, val applyToAll: Boolean = false)

/** Asked when a target exists. Called on the worker thread; may block while the user decides. */
fun interface ConflictResolver { fun resolve(target: File): Resolution }

/** Lets the user stop a running job. */
class JobControl {
    @Volatile var cancelled: Boolean = false
        private set
    fun cancel() { cancelled = true }
}

/** Receives progress: bytes done of bytes in total, and the name being worked on. */
fun interface ProgressSink { fun update(doneBytes: Long, totalBytes: Long, current: String) }

/**
 * What a job did. [placed] pairs each top-level source with where it ended up (what "undo" needs);
 * [skipped] counts items left alone because the user chose Skip; [failed] explains each item that could not be handled.
 */
data class OpResult(
    val placed: List<Pair<File, File>> = emptyList(),
    val skipped: Int = 0,
    val failed: List<String> = emptyList(),
    val cancelled: Boolean = false,
) {
    val ok: Boolean get() = failed.isEmpty() && !cancelled
}

/** One entry of a zip, for "view contents". */
data class ZipItem(val name: String, val size: Long, val directory: Boolean)

object FileOps {

    private const val BUFFER = 64 * 1024

    // ── Small helpers ─────────────────────────────────────────────────────────

    fun isLink(file: File): Boolean = try { Files.isSymbolicLink(file.toPath()) } catch (_: Exception) { false }

    /** Total bytes of every file under [file] (links are not followed). */
    fun sizeOf(file: File): Long {
        if (isLink(file)) return 0L
        if (file.isFile) return file.length()
        var total = 0L
        file.listFiles()?.forEach { total += sizeOf(it) }
        return total
    }

    /** Number of files and folders under [dir] (not counting [dir]). */
    fun countItems(dir: File): Int {
        if (!dir.isDirectory || isLink(dir)) return 0
        var n = 0
        dir.listFiles()?.forEach { n += 1 + countItems(it) }
        return n
    }

    /** True when [child] is [parent] itself or lies anywhere under it. */
    fun isInside(child: File, parent: File): Boolean {
        val c = canonical(child).path
        val p = canonical(parent).path
        return c == p || c.startsWith(p + File.separator)
    }

    private fun canonical(file: File): File = try { file.canonicalFile } catch (_: IOException) { file.absoluteFile }

    /** [name] in [dir], or "name (1).ext", "name (2).ext" … when that is taken. */
    fun uniqueName(dir: File, name: String): File {
        val first = File(dir, name)
        if (!first.exists() && !isLink(first)) return first
        val dot = name.lastIndexOf('.')
        val stem = if (dot > 0) name.substring(0, dot) else name
        val ext = if (dot > 0) name.substring(dot) else ""
        var n = 1
        var candidate = File(dir, "$stem ($n)$ext")
        while (candidate.exists() || isLink(candidate)) {
            n++
            candidate = File(dir, "$stem ($n)$ext")
        }
        return candidate
    }

    /** Why [name] cannot be used as a file name in [dir], or null when it can. [except] is the file being renamed. */
    fun checkName(name: String, dir: File, except: File? = null): String? {
        val trimmed = name.trim()
        return when {
            trimmed.isEmpty() -> "Enter a name"
            trimmed == "." || trimmed == ".." -> "That name is not allowed"
            trimmed.contains('/') || trimmed.contains('\u0000') -> "A name cannot contain /"
            trimmed.length > 255 -> "That name is too long"
            else -> {
                val target = File(dir, trimmed)
                val taken = (target.exists() || isLink(target)) &&
                    !(except != null && canonical(except) == canonical(target))
                if (taken) "\"$trimmed\" already exists" else null
            }
        }
    }

    // ── Create / rename / delete ──────────────────────────────────────────────

    fun createFolder(parent: File, name: String): File? {
        val dir = File(parent, name.trim())
        return if (checkName(name, parent) == null && dir.mkdir()) dir else null
    }

    fun createFile(parent: File, name: String): File? {
        val file = File(parent, name.trim())
        return try { if (checkName(name, parent) == null && file.createNewFile()) file else null } catch (_: IOException) { null }
    }

    fun rename(file: File, newName: String): File? {
        val parent = file.parentFile ?: return null
        if (checkName(newName, parent, except = file) != null) return null
        val target = File(parent, newName.trim())
        if (target == file) return file
        return if (file.renameTo(target)) target else null
    }

    /** Deletes [file] and everything under it. A symbolic link is removed itself, never followed. */
    fun deleteTree(file: File): Boolean {
        if (!isLink(file) && file.isDirectory) {
            file.listFiles()?.forEach { deleteTree(it) }
        }
        return file.delete() || !file.exists()
    }

    fun delete(files: List<File>, control: JobControl = JobControl(), progress: ProgressSink? = null): OpResult {
        val failed = ArrayList<String>()
        var done = 0L
        for (f in files) {
            if (control.cancelled) return OpResult(failed = failed, cancelled = true)
            progress?.update(done, files.size.toLong(), f.name)
            if (!deleteTree(f)) failed += "${f.name}: could not be deleted"
            done++
        }
        progress?.update(done, files.size.toLong(), "")
        return OpResult(failed = failed)
    }

    // ── Copy and move ─────────────────────────────────────────────────────────

    /** The state of one running job. */
    private class Job(
        val resolver: ConflictResolver?,
        val control: JobControl,
        val sink: ProgressSink?,
        val total: Long,
    ) {
        var done = 0L
        var remembered: Choice? = null
        var skipped = 0
        val failed = ArrayList<String>()
        var cancelled = false

        fun stop(): Boolean {
            if (control.cancelled) cancelled = true
            return cancelled
        }

        fun tick(name: String) { sink?.update(done, total, name) }
    }

    fun copy(
        sources: List<File>,
        destDir: File,
        resolver: ConflictResolver? = null,
        control: JobControl = JobControl(),
        progress: ProgressSink? = null,
    ): OpResult = transferAll(sources, destDir, move = false, resolver, control, progress)

    fun move(
        sources: List<File>,
        destDir: File,
        resolver: ConflictResolver? = null,
        control: JobControl = JobControl(),
        progress: ProgressSink? = null,
    ): OpResult = transferAll(sources, destDir, move = true, resolver, control, progress)

    private fun transferAll(
        sources: List<File>,
        destDir: File,
        move: Boolean,
        resolver: ConflictResolver?,
        control: JobControl,
        progress: ProgressSink?,
    ): OpResult {
        if (!destDir.isDirectory) return OpResult(failed = listOf("${destDir.name}: not a folder"))
        val job = Job(resolver, control, progress, sources.sumOf { sizeOf(it) })
        val placed = ArrayList<Pair<File, File>>()
        for (src in sources) {
            if (job.stop()) break
            if (!src.exists() && !isLink(src)) { job.failed += "${src.name}: no longer exists"; continue }
            if (src.isDirectory && isInside(destDir, src)) {
                job.failed += "${src.name}: a folder cannot be put inside itself"
                continue
            }
            if (move && canonical(src.parentFile ?: src) == canonical(destDir)) { job.skipped++; continue }   // already there
            transfer(src, File(destDir, src.name), job, move)?.let { placed += src to it }
        }
        progress?.update(job.done, job.total, "")
        return OpResult(placed = placed, skipped = job.skipped, failed = job.failed, cancelled = job.cancelled)
    }

    /**
     * Decides where [wanted] really goes when something may already be there: the target to write, or null to leave
     * it alone (skipped, or the job was cancelled). [source] is the file coming in, when there is one on disk.
     */
    private fun settle(source: File?, wanted: File, job: Job): File? {
        if (!wanted.exists() && !isLink(wanted)) return wanted
        val sameFile = source != null && canonical(source) == canonical(wanted)
        val choice = when {
            sameFile -> Choice.KEEP_BOTH
            job.remembered != null -> job.remembered!!
            else -> {
                val answer = job.resolver?.resolve(wanted) ?: Resolution(Choice.KEEP_BOTH)
                if (answer.applyToAll) job.remembered = answer.choice
                answer.choice
            }
        }
        return when (choice) {
            Choice.CANCEL -> { job.cancelled = true; null }
            Choice.SKIP -> { job.skipped++; null }
            Choice.KEEP_BOTH -> uniqueName(wanted.parentFile ?: return null, wanted.name)
            Choice.REPLACE -> {
                // A folder coming onto a folder is merged; anything else is replaced.
                val merging = source != null && source.isDirectory && wanted.isDirectory && !isLink(wanted)
                if (merging) wanted
                else if (deleteTree(wanted)) wanted
                else { job.failed += "${wanted.name}: could not be replaced"; null }
            }
        }
    }

    /** Puts [src] at [wanted] (or beside it, or not at all, as [settle] decides). Returns where it ended up. */
    private fun transfer(src: File, wanted: File, job: Job, move: Boolean): File? {
        if (job.stop()) return null
        val dest = settle(src, wanted, job) ?: return null
        try {
            if (src.isDirectory && !isLink(src)) {
                if (move && !dest.exists() && src.renameTo(dest)) return dest
                if (!dest.exists() && !dest.mkdirs()) { job.failed += "${src.name}: could not create the folder"; return null }
                val kids = src.listFiles()
                if (kids == null) { job.failed += "${src.name}: could not be read"; return null }
                for (kid in kids) {
                    if (job.stop()) return dest
                    transfer(kid, File(dest, kid.name), job, move)
                }
                if (move && !job.cancelled) src.delete()                  // only succeeds when everything left it
                return dest
            }
            if (isLink(src) && src.isDirectory) { job.failed += "${src.name}: a link to a folder is skipped"; return null }
            if (move && src.renameTo(dest)) {
                job.done += dest.length()
                job.tick(src.name)
                return dest
            }
            if (!copyFile(src, dest, job)) return null
            if (move) src.delete()
            return dest
        } catch (e: IOException) {
            job.failed += "${src.name}: ${e.message ?: "could not be handled"}"
            return null
        } catch (e: SecurityException) {
            job.failed += "${src.name}: not allowed"
            return null
        }
    }

    /** Copies one file's bytes. False when it failed or the job was cancelled (the partial target is removed). */
    private fun copyFile(src: File, dest: File, job: Job): Boolean {
        dest.parentFile?.mkdirs()
        var finished = false
        try {
            src.inputStream().use { input ->
                dest.outputStream().use { out ->
                    val buffer = ByteArray(BUFFER)
                    while (true) {
                        if (job.stop()) break
                        val n = input.read(buffer)
                        if (n < 0) { finished = true; break }
                        out.write(buffer, 0, n)
                        job.done += n
                        job.tick(src.name)
                    }
                }
            }
        } catch (e: IOException) {
            dest.delete()
            job.failed += "${src.name}: ${e.message ?: "could not be copied"}"
            return false
        }
        if (!finished) { dest.delete(); return false }
        dest.setLastModified(src.lastModified())
        return true
    }

    // ── Zip ───────────────────────────────────────────────────────────────────

    /** Packs [sources] (folders with everything in them) into [dest], names kept relative to each source's folder. */
    fun zip(
        sources: List<File>,
        dest: File,
        control: JobControl = JobControl(),
        progress: ProgressSink? = null,
    ): OpResult {
        val job = Job(null, control, progress, sources.sumOf { sizeOf(it) })
        try {
            ZipOutputStream(BufferedOutputStream(dest.outputStream())).use { zos ->
                for (src in sources) {
                    if (job.stop()) break
                    zipTree(src, src.name, dest, zos, job)
                }
            }
        } catch (e: IOException) {
            dest.delete()
            return OpResult(failed = listOf("${dest.name}: ${e.message ?: "could not be written"}"))
        }
        if (job.cancelled) { dest.delete(); return OpResult(cancelled = true) }
        progress?.update(job.done, job.total, "")
        return OpResult(placed = listOf(dest to dest), failed = job.failed)
    }

    private fun zipTree(file: File, entryName: String, archive: File, zos: ZipOutputStream, job: Job) {
        if (job.stop()) return
        if (canonical(file) == canonical(archive) || isLink(file)) return          // never pack the archive into itself
        if (file.isDirectory) {
            zos.putNextEntry(ZipEntry("$entryName/"))
            zos.closeEntry()
            file.listFiles()?.forEach { zipTree(it, "$entryName/${it.name}", archive, zos, job) }
            return
        }
        try {
            zos.putNextEntry(ZipEntry(entryName).apply { time = file.lastModified() })
            file.inputStream().use { input ->
                val buffer = ByteArray(BUFFER)
                while (true) {
                    if (job.stop()) break
                    val n = input.read(buffer)
                    if (n < 0) break
                    zos.write(buffer, 0, n)
                    job.done += n
                    job.tick(file.name)
                }
            }
            zos.closeEntry()
        } catch (e: IOException) {
            job.failed += "${file.name}: ${e.message ?: "could not be packed"}"
        }
    }

    /** Lists a zip's entries, at most [limit] of them. */
    fun listZip(zip: File, limit: Int = 5000): List<ZipItem> = ZipFile(zip).use { zf ->
        val out = ArrayList<ZipItem>()
        val entries = zf.entries()
        while (entries.hasMoreElements() && out.size < limit) {
            val e = entries.nextElement()
            out += ZipItem(e.name, e.size, e.isDirectory)
        }
        out
    }

    /**
     * Unpacks [zip] into [destDir]. An entry whose path would leave [destDir] ("../x") is refused, not written.
     * Returns every file written under [OpResult.placed] as entry → file.
     */
    fun unzip(
        zip: File,
        destDir: File,
        resolver: ConflictResolver? = null,
        control: JobControl = JobControl(),
        progress: ProgressSink? = null,
    ): OpResult {
        if (!destDir.isDirectory && !destDir.mkdirs()) return OpResult(failed = listOf("${destDir.name}: could not create the folder"))
        val root = canonical(destDir)
        val placed = ArrayList<Pair<File, File>>()
        var job: Job? = null
        try {
            ZipFile(zip).use { zf ->
                val total = zf.entries().asSequence().filter { !it.isDirectory }.sumOf { maxOf(it.size, 0L) }
                val j = Job(resolver, control, progress, total)
                job = j
                val entries = zf.entries()
                while (entries.hasMoreElements()) {
                    if (j.stop()) break
                    val entry = entries.nextElement()
                    val target = File(destDir, entry.name)
                    val resolved = canonical(target)
                    if (resolved.path != root.path && !resolved.path.startsWith(root.path + File.separator)) {
                        j.failed += "${entry.name}: refused (it points outside the folder)"
                        continue
                    }
                    if (entry.isDirectory) { target.mkdirs(); continue }
                    target.parentFile?.mkdirs()
                    val dest = settle(null, target, j) ?: continue
                    try {
                        zf.getInputStream(entry).use { input ->
                            dest.outputStream().use { out ->
                                val buffer = ByteArray(BUFFER)
                                while (true) {
                                    if (j.stop()) break
                                    val n = input.read(buffer)
                                    if (n < 0) break
                                    out.write(buffer, 0, n)
                                    j.done += n
                                    j.tick(entry.name)
                                }
                            }
                        }
                        if (j.cancelled) dest.delete() else {
                            if (entry.time > 0) dest.setLastModified(entry.time)
                            placed += zip to dest
                        }
                    } catch (e: IOException) {
                        dest.delete()
                        j.failed += "${entry.name}: ${e.message ?: "could not be extracted"}"
                    }
                }
            }
        } catch (e: IOException) {
            return OpResult(placed = placed, failed = listOf("${zip.name}: ${e.message ?: "is not a readable zip"}"))
        }
        val j = job
        return OpResult(placed = placed, skipped = j?.skipped ?: 0, failed = j?.failed ?: emptyList(), cancelled = j?.cancelled ?: false)
    }

    // ── Checksum ──────────────────────────────────────────────────────────────

    /** SHA-256 of [file] as lower-case hex, or null when it was cancelled or could not be read. */
    fun sha256(file: File, control: JobControl = JobControl()): String? = try {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(BUFFER)
            while (true) {
                if (control.cancelled) return null
                val n = input.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
            }
        }
        digest.digest().joinToString("") { "%02x".format(it) }
    } catch (_: IOException) {
        null
    }
}

// ── Trash ─────────────────────────────────────────────────────────────────────

/** One thing in the trash: where it is now, where it came from, when it was deleted. */
data class TrashItem(val file: File, val origin: String, val deletedAt: Long, val name: String)

/**
 * The in-app trash. A deleted file is MOVED into a hidden folder on its own volume (`.eevdf_trash`), which is instant
 * even for a large folder, and a small `.origin` note beside it remembers where it came from.
 */
object Trash {
    const val DIR_NAME = ".eevdf_trash"
    const val KEEP_DAYS = 30
    private const val ORIGIN = ".origin"
    private const val SEPARATOR = "__"

    fun dirFor(volumeRoot: File): File = File(volumeRoot, DIR_NAME)

    /** Moves [file] into [trashDir]. Null when it could not be moved (the caller may then offer to delete it for good). */
    fun trash(file: File, trashDir: File, now: Long): File? {
        if (!trashDir.isDirectory && !trashDir.mkdirs()) return null
        val target = FileOps.uniqueName(trashDir, "$now$SEPARATOR${file.name}")
        val origin = file.absolutePath
        if (!file.renameTo(target)) return null
        try { File(trashDir, target.name + ORIGIN).writeText(origin) } catch (_: IOException) { /* restored next to nothing, but still recoverable */ }
        return target
    }

    fun list(trashDir: File): List<TrashItem> {
        val files = trashDir.listFiles() ?: return emptyList()
        return files
            .filter { !it.name.endsWith(ORIGIN) }
            .map { f ->
                val sep = f.name.indexOf(SEPARATOR)
                val at = if (sep > 0) f.name.substring(0, sep).toLongOrNull() ?: f.lastModified() else f.lastModified()
                val shown = if (sep > 0) f.name.substring(sep + SEPARATOR.length) else f.name
                val origin = try { File(trashDir, f.name + ORIGIN).readText() } catch (_: IOException) { "" }
                TrashItem(f, origin, at, shown)
            }
            .sortedByDescending { it.deletedAt }
    }

    /** Puts [item] back where it was (beside it with a new name when that spot is taken). Null when that fails. */
    fun restore(item: TrashItem): File? {
        val origin = if (item.origin.isNotEmpty()) File(item.origin) else return null
        val parent = origin.parentFile ?: return null
        if (!parent.isDirectory && !parent.mkdirs()) return null
        val target = FileOps.uniqueName(parent, origin.name)
        if (!item.file.renameTo(target)) return null
        File(item.file.parentFile, item.file.name + ORIGIN).delete()
        return target
    }

    fun deleteForever(item: TrashItem): Boolean {
        File(item.file.parentFile, item.file.name + ORIGIN).delete()
        return FileOps.deleteTree(item.file)
    }

    /** Deletes what has been in the trash longer than [olderThanMs]. Returns how many items went. */
    fun purge(trashDir: File, olderThanMs: Long, now: Long): Int {
        var n = 0
        for (item in list(trashDir)) {
            if (now - item.deletedAt > olderThanMs && deleteForever(item)) n++
        }
        return n
    }

    fun empty(trashDir: File): Int {
        var n = 0
        for (item in list(trashDir)) if (deleteForever(item)) n++
        return n
    }
}
