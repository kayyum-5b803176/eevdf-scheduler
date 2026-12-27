package com.eevdf.capabilities.multidevicesync

import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.storage.StorageManager
import java.io.File

/** A real folder path as the tree URI the sync stores; null when the path is on no known volume (out of `sync-coordinator.kt`, 7.77.0). */
internal fun pathToTreeUri(context: Context, dir: File): Uri? {
    val target = try { dir.canonicalFile } catch (_: Exception) { dir.absoluteFile }
    fun relativeTo(root: File?): String? {
        if (root == null) return null
        val r = try { root.canonicalFile } catch (_: Exception) { root.absoluteFile }
        if (target.path == r.path) return ""
        return if (target.path.startsWith(r.path + "/")) target.path.substring(r.path.length + 1) else null
    }
    val primary = relativeTo(Environment.getExternalStorageDirectory())
    val docId = if (primary != null) {
        "primary:$primary"
    } else {
        val sm = context.getSystemService(Context.STORAGE_SERVICE) as StorageManager
        val hit = sm.storageVolumes.firstNotNullOfOrNull { v ->
            val uuid = v.uuid
            val rel = relativeTo(v.directory)
            if (uuid != null && rel != null) "$uuid:$rel" else null
        }
        hit ?: return null
    }
    return Uri.parse("content://com.android.externalstorage.documents/tree/" + Uri.encode(docId))
}

/**
 * Turns the folder-picker's tree URI into a real path, so files are read
 * and appended with plain java.io — an append through the Storage Access
 * Framework cannot be flushed to the card reliably.
 *
 *   primary:Download/Sync   → /storage/emulated/<user>/Download/Sync
 *   ABCD-1234:Sync          → /storage/ABCD-1234/Sync      (SD card / USB)
 */
internal fun treeUriToFile(context: Context, treeUri: Uri): File? = try {
    val rawPath = treeUri.path
    if (rawPath == null || !rawPath.startsWith("/tree/")) {
        null
    } else {
        val docId = rawPath.removePrefix("/tree/").substringBefore("/document/")
        val colon = docId.indexOf(':')
        if (colon < 0) {
            null
        } else {
            val volume = docId.substring(0, colon)
            val relative = docId.substring(colon + 1)
            val root: File? = if (volume.equals("primary", ignoreCase = true)) {
                Environment.getExternalStorageDirectory()
            } else {
                val sm = context.getSystemService(Context.STORAGE_SERVICE) as StorageManager
                sm.storageVolumes.firstOrNull { it.uuid?.equals(volume, ignoreCase = true) == true }?.directory
                    ?: File("/storage/$volume").takeIf { it.isDirectory }
            }
            root?.let { if (relative.isEmpty()) it else File(it, relative) }
        }
    }
} catch (_: Exception) {
    null
}

/** The chosen folder as the user knows it: "SD card (ABCD-1234) / Sync". */
internal fun displayPath(uri: Uri): String {
    val docId = (uri.path ?: return uri.toString()).removePrefix("/tree/").substringBefore("/document/")
    val colon = docId.indexOf(':')
    if (colon < 0) return docId
    val volume = docId.substring(0, colon)
    val relative = docId.substring(colon + 1)
    val label = if (volume.equals("primary", ignoreCase = true)) "Internal storage" else "SD card ($volume)"
    return if (relative.isEmpty()) label else "$label / $relative"
}

/** Why the folder chosen as [uri] cannot be used now, for the user. */
internal fun folderProblem(uri: Uri?): String = when {
    uri == null -> "No sync folder chosen"
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && !Environment.isExternalStorageManager() ->
        "Allow 'All files access' for this app so it can use the sync folder"
    else -> "Sync folder is not reachable (is the SD card inserted?)"
}

/**
 * A cheap "did anything change" check: the names and sizes of the files
 * other members than [me] write. No file is opened.
 */
internal fun fingerprint(dir: File, me: String): String {
    val mine = "j-$me-"
    val sb = StringBuilder()
    for (sub in listOf("journal", "snap")) {
        val files = File(File(dir, SyncFolder.DIR), sub).listFiles() ?: continue
        for (f in files.sortedBy { it.name }) {
            if (f.name.startsWith(mine)) continue
            sb.append(f.name).append(':').append(f.length()).append(';')
        }
    }
    return sb.toString()
}
