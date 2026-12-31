package com.eevdf.kernel.network

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A folder of a capability is reached only through its switch file (7.41.0). For every sub-folder that has `<folder>-switch.kt`,
 * no file outside that folder may name a class, object, interface, enum or alias the folder declares, except the ones declared in
 * the switch file itself and in its `*-plug.kt` file, what a socket asks and answers (7.98.0). So a wrong change inside a folder cannot reach another folder except through the switch's few functions.
 * Only top-level names count (a nested type with the same name is another thing). Comments and string literals are ignored; the top folder's `manifest.kt` (the router) only lists addresses and is not checked,
 * and neither is `task-database.kt`, which must name every table and its queries.
 */
class FolderSwitchTest {

    private fun root(): File {
        var dir: File? = File("").absoluteFile
        while (dir != null && !File(dir, "settings.gradle.kts").exists()) dir = dir.parentFile
        return dir ?: error("no repository root")
    }

    private fun code(file: File): String = file.readText()
        .replace(Regex("/\\*.*?\\*/", RegexOption.DOT_MATCHES_ALL), "")
        .replace(Regex("//[^\\n]*"), "")
        .replace(Regex("\"[^\"\\n]*\""), "\"\"")

    /**
     * Capabilities whose sub-folder is not sorted yet. multi-device-sync made `logic/` in 7.39.0 only to give one endpoint a real
     * switch folder; its other files still use the folder's classes directly. Sorting it removes it from this list (a ratchet:
     * the list may only shrink).
     */
    private val notSortedYet = setOf("multi-device-sync")

    /** Two boxes that are still tied together: `fair/` has a switch for the VRT only (7.97.0). May only shrink, as the list above. */
    private val notCutYet = setOf("task-scheduling: next/order-rule.kt names EevdfScheduler")

    private val declaration = Regex("^(?:(?:internal|private|public|data|sealed|enum|abstract|open|annotation)\\s+)*(?:class|object|interface|typealias)\\s+([A-Za-z0-9_]+)", RegexOption.MULTILINE)

    private fun declared(file: File): Set<String> = declaration.findAll(code(file)).map { it.groupValues[1] }.toSet()

    @Test
    fun `no file reaches into another folder of its capability except through that folder's switch file`() {
        val failures = mutableListOf<String>()
        var folders = 0
        for (capability in File(root(), "capabilities").listFiles { f -> f.isDirectory }!!.sortedBy { it.name }) {
            if (capability.name in notSortedYet) continue
            val top = File(capability, "src/main").walkTopDown().firstOrNull { it.name == "manifest.kt" }?.parentFile ?: continue
            val files = top.walkTopDown().filter { it.isFile && it.extension == "kt" && it != File(top, "manifest.kt") && it.name != "task-database.kt" }.toList()
            fun folderOf(f: File) = f.parentFile.relativeTo(top).path.replace(File.separatorChar, '/')
            val switched = files.map { folderOf(it) }.filter { it.isNotEmpty() && File(top, "$it/${it.substringAfterLast('/')}-switch.kt").exists() }.toSet()
            for (folder in switched) {
                folders++
                val inside = files.filter { folderOf(it) == folder || folderOf(it).startsWith("$folder/") }
                val switchFile = File(top, "$folder/${folder.substringAfterLast('/')}-switch.kt")
                val doors = inside.filter { it == switchFile || it.name.endsWith("-plug.kt") }
                val hidden = (inside - doors.toSet()).flatMap { declared(it) }.toSet() - doors.flatMap { declared(it) }.toSet()
                for (outsider in files - inside.toSet()) {
                    val text = code(outsider)
                    for (name in hidden) {
                        if ("${capability.name}: ${outsider.relativeTo(top)} names $name" in notCutYet) continue
                        if (Regex("\\b${Regex.escape(name)}\\b").containsMatchIn(text)) {
                            failures += "${capability.name}: ${outsider.relativeTo(top)} names $name, which is inside $folder/; go through $folder/${folder.substringAfterLast('/')}-switch.kt"
                        }
                    }
                }
            }
        }
        assertTrue("no folder with a switch file was found, so nothing was checked", folders > 0)
        assertTrue(failures.joinToString("\n"), failures.isEmpty())
    }
}
