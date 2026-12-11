package com.eevdf.capabilities.filemanager

import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// Listing, sorting, searching and the way sizes and dates are written. Plain JVM, unit-tested.

enum class SortKey(val label: String) { NAME("Name"), DATE("Date modified"), SIZE("Size"), TYPE("Type") }

data class Sorting(val key: SortKey = SortKey.NAME, val ascending: Boolean = true)

object Listing {

    /** Folders always come first; inside each group [sorting] decides. */
    fun comparator(sorting: Sorting): Comparator<File> {
        val within: Comparator<File> = when (sorting.key) {
            SortKey.NAME -> Comparator<File> { a, b -> naturalCompare(a.name, b.name) }
            SortKey.DATE -> Comparator<File> { a, b -> a.lastModified().compareTo(b.lastModified()) }
            SortKey.SIZE -> Comparator<File> { a, b -> sizeKey(a).compareTo(sizeKey(b)) }
            SortKey.TYPE -> Comparator<File> { a, b ->
                val byType = Fmt.extension(a).compareTo(Fmt.extension(b))
                if (byType != 0) byType else naturalCompare(a.name, b.name)
            }
        }
        val directed = if (sorting.ascending) within else within.reversed()
        return Comparator<File> { a, b ->
            val aDir = a.isDirectory
            val bDir = b.isDirectory
            when {
                aDir && !bDir -> -1
                !aDir && bDir -> 1
                else -> directed.compare(a, b)
            }
        }
    }

    private fun sizeKey(f: File): Long = if (f.isDirectory) 0L else f.length()

    /**
     * The contents of [dir], or null when it cannot be read. With [extensions] set, files that do not end in one of
     * them are left out (folders always stay, so the way to a file is never cut off).
     */
    fun list(dir: File, showHidden: Boolean, sorting: Sorting, extensions: Set<String>? = null): List<File>? {
        val all = dir.listFiles() ?: return null
        return all
            .filter { showHidden || !it.name.startsWith(".") }
            .filter { it.isDirectory || matches(it, extensions) }
            .sortedWith(comparator(sorting))
    }

    fun matches(file: File, extensions: Set<String>?): Boolean =
        extensions.isNullOrEmpty() || Fmt.extension(file) in extensions

    /**
     * Every file and folder under [root] whose name contains [query] (case ignored), at most [limit] of them,
     * stopping early when [cancelled] says so.
     */
    fun search(
        root: File,
        query: String,
        showHidden: Boolean,
        limit: Int = 500,
        cancelled: () -> Boolean = { false },
    ): List<File> {
        val needle = query.trim().lowercase(Locale.getDefault())
        if (needle.isEmpty()) return emptyList()
        val found = ArrayList<File>()
        fun walk(dir: File) {
            if (cancelled() || found.size >= limit) return
            val kids = dir.listFiles() ?: return
            for (kid in kids) {
                if (cancelled() || found.size >= limit) return
                if (!showHidden && kid.name.startsWith(".")) continue
                if (kid.name.lowercase(Locale.getDefault()).contains(needle)) found += kid
                if (kid.isDirectory && !FileOps.isLink(kid)) walk(kid)
            }
        }
        walk(root)
        return found
    }

    /** "file2" before "file10": digits are compared as numbers, the rest ignoring case. */
    fun naturalCompare(a: String, b: String): Int {
        var i = 0
        var j = 0
        while (i < a.length && j < b.length) {
            val ca = a[i]
            val cb = b[j]
            if (ca.isDigit() && cb.isDigit()) {
                var ei = i
                while (ei < a.length && a[ei].isDigit()) ei++
                var ej = j
                while (ej < b.length && b[ej].isDigit()) ej++
                val na = a.substring(i, ei).trimStart('0')
                val nb = b.substring(j, ej).trimStart('0')
                if (na.length != nb.length) return na.length.compareTo(nb.length)
                val c = na.compareTo(nb)
                if (c != 0) return c
                i = ei
                j = ej
            } else {
                val c = ca.lowercaseChar().compareTo(cb.lowercaseChar())
                if (c != 0) return c
                i++
                j++
            }
        }
        return (a.length - i).compareTo(b.length - j)
    }
}

object Fmt {

    /** "2.1 MB". */
    fun size(bytes: Long): String = when {
        bytes < 1024L -> "$bytes B"
        bytes < 1024L * 1024L -> "%.1f KB".format(Locale.US, bytes / 1024.0)
        bytes < 1024L * 1024L * 1024L -> "%.1f MB".format(Locale.US, bytes / (1024.0 * 1024.0))
        else -> "%.2f GB".format(Locale.US, bytes / (1024.0 * 1024.0 * 1024.0))
    }

    fun dateTime(ms: Long): String = SimpleDateFormat("d MMM yyyy HH:mm", Locale.getDefault()).format(Date(ms))

    /** Lower-case extension without the dot ("zip"), or "" when there is none. */
    fun extension(file: File): String {
        val dot = file.name.lastIndexOf('.')
        return if (dot > 0 && dot < file.name.length - 1) file.name.substring(dot + 1).lowercase(Locale.ROOT) else ""
    }

    /** One symbol for the row. */
    fun icon(file: File): String = when {
        file.isDirectory -> "📁"
        extension(file) in IMAGE -> "🖼"
        extension(file) in ARCHIVE -> "🗜"
        extension(file) in TEXT -> "📝"
        extension(file) in AUDIO_VIDEO -> "🎞"
        else -> "📄"
    }

    val IMAGE = setOf("png", "jpg", "jpeg", "gif", "webp", "bmp")
    val ARCHIVE = setOf("zip")
    val TEXT = setOf("txt", "log", "md", "json", "xml", "csv", "html", "htm", "kt", "java", "gradle", "kts", "yml", "yaml", "ini", "conf", "properties", "sh", "py", "js", "css")
    private val AUDIO_VIDEO = setOf("mp3", "wav", "ogg", "m4a", "flac", "mp4", "mkv", "avi", "mov", "webm", "3gp")

    /** "a, b, c" for the breadcrumb of [path] below [root]: the folder names after the root. */
    fun below(root: File, path: File): List<String> {
        val r = root.absolutePath.trimEnd('/')
        val p = path.absolutePath.trimEnd('/')
        if (p == r || !p.startsWith("$r/")) return emptyList()
        return p.removePrefix("$r/").split('/').filter { it.isNotEmpty() }
    }
}
