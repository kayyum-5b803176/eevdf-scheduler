package com.eevdf.capabilities.multidevicesync.logic

import android.content.Context
import android.net.Uri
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
