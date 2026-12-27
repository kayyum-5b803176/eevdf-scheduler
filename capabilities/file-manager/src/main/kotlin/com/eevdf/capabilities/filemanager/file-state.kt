package com.eevdf.capabilities.filemanager

import android.content.Context
import android.os.Environment
import android.os.storage.StorageManager
import com.eevdf.capabilities.navigationroutes.FileManagerRoute
import java.io.File

/** A place files live: a storage volume, or this app's own data. */
data class StorageRoot(val label: String, val dir: File, val isAppData: Boolean = false)

object StorageRoots {

    /** Internal storage, every mounted SD card or USB drive, and this app's private data. */
    fun list(ctx: Context): List<StorageRoot> {
        val out = ArrayList<StorageRoot>()
        out += StorageRoot("Internal storage", Environment.getExternalStorageDirectory())
        val sm = ctx.getSystemService(Context.STORAGE_SERVICE) as StorageManager
        for (volume in sm.storageVolumes) {
            if (volume.isPrimary) continue
            if (volume.state != Environment.MEDIA_MOUNTED) continue
            val dir = volume.directory ?: continue
            out += StorageRoot(volume.getDescription(ctx) ?: "SD card", dir)
        }
        out += StorageRoot("App data", appDataDir(ctx), isAppData = true)
        return out
    }

    fun appDataDir(ctx: Context): File = ctx.filesDir.parentFile ?: ctx.filesDir

    /** The root [path] lies under (the deepest one when they nest), or null. */
    fun rootOf(path: File, roots: List<StorageRoot>): StorageRoot? =
        roots.filter { FileOps.isInside(path, it.dir) }.maxByOrNull { it.dir.absolutePath.length }
}

/** What the file manager may touch inside this app's own data. */
object AppDataGuard {

    fun safetyDir(ctx: Context): File = File(ctx.filesDir, "safety-copies")

    /**
     * True for anything in the app's private data except the safety copies: browsing it is allowed, changing it is not —
     * the live database and the settings must not be renamed, moved or deleted by a file manager.
     */
    fun isProtected(ctx: Context, file: File): Boolean {
        val data = StorageRoots.appDataDir(ctx)
        if (!FileOps.isInside(file, data)) return false
        val safety = safetyDir(ctx)
        return !(FileOps.isInside(file, safety) && file.absolutePath != safety.absolutePath)
    }
}

/** Where each action starts, and what its screen is called. */
object Actions {

    fun title(action: String): String = when (action) {
        FileManagerRoute.ACTION_EXPORT -> "Export backup"
        FileManagerRoute.ACTION_IMPORT -> "Import backup"
        FileManagerRoute.ACTION_SYNC   -> "Sync folder"
        FileManagerRoute.ACTION_SAFETY -> "Safety copies"
        FileManagerRoute.ACTION_APP    -> "Export application"
        else                           -> "Files"
    }

    /** The folder an action opens in when it has never been used and the caller named none. */
    fun defaultDir(ctx: Context, action: String): File {
        val internal = Environment.getExternalStorageDirectory()
        return when (action) {
            FileManagerRoute.ACTION_EXPORT, FileManagerRoute.ACTION_APP ->
                File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS), "eevdf")
            FileManagerRoute.ACTION_IMPORT ->
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
            FileManagerRoute.ACTION_SAFETY -> AppDataGuard.safetyDir(ctx)
            else -> internal
        }
    }

    /**
     * The folder to open: the caller's [startPath] when it is a real folder, else where this action was last, else
     * its default, else internal storage. A default that does not exist yet is created.
     */
    fun startDir(ctx: Context, action: String, startPath: String?, prefs: FileManagerPrefs): File {
        startPath?.let { File(it).takeIf { f -> f.isDirectory }?.let { return it } }
        prefs.lastPath(action)?.let { File(it).takeIf { f -> f.isDirectory }?.let { return it } }
        val default = defaultDir(ctx, action)
        if (!default.isDirectory) default.mkdirs()
        return if (default.isDirectory) default else Environment.getExternalStorageDirectory()
    }
}

/** What the file manager remembers: each action's own folder, the sort, hidden files, bookmarks, recent folders. */
class FileManagerPrefs(ctx: Context) {

    private val prefs = ctx.applicationContext.getSharedPreferences(NAME, Context.MODE_PRIVATE)

    fun lastPath(action: String): String? = prefs.getString("path_$action", null)
    fun setLastPath(action: String, path: String) { prefs.edit().putString("path_$action", path).apply() }

    var sorting: Sorting
        get() = Sorting(
            runCatching { SortKey.valueOf(prefs.getString("sort_key", SortKey.NAME.name) ?: SortKey.NAME.name) }.getOrDefault(SortKey.NAME),
            prefs.getBoolean("sort_asc", true),
        )
        set(value) { prefs.edit().putString("sort_key", value.key.name).putBoolean("sort_asc", value.ascending).apply() }

    var showHidden: Boolean
        get() = prefs.getBoolean("show_hidden", false)
        set(value) { prefs.edit().putBoolean("show_hidden", value).apply() }

    fun bookmarks(): List<String> = readList("bookmarks")
    fun isBookmarked(path: String): Boolean = path in bookmarks()
    fun toggleBookmark(path: String): Boolean {
        val list = bookmarks().toMutableList()
        val added = if (path in list) { list.remove(path); false } else { list.add(path); true }
        writeList("bookmarks", list)
        return added
    }
    fun removeBookmark(path: String) { writeList("bookmarks", bookmarks().filter { it != path }) }

    fun recents(): List<String> = readList("recents")
    fun pushRecent(path: String) {
        val list = (listOf(path) + recents().filter { it != path }).take(MAX_RECENTS)
        writeList("recents", list)
    }

    private fun readList(key: String): List<String> =
        (prefs.getString(key, "") ?: "").split('\n').filter { it.isNotEmpty() }

    private fun writeList(key: String, list: List<String>) {
        prefs.edit().putString(key, list.joinToString("\n")).apply()
    }

    companion object {
        private const val NAME = "eevdf_file_manager"
        private const val MAX_RECENTS = 12
    }
}
