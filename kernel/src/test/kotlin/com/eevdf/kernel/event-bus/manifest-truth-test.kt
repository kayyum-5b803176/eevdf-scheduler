package com.eevdf.kernel.eventbus

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A capability's manifest must say what its code does (7.29.0). The test reads every capability's source, finds the
 * topics it publishes, subscribes to, asks and answers, and fails for each one its `manifest.kt` does not declare.
 * It checks one way (used ⊆ declared): a declared topic that is not used yet is allowed, an undeclared one is not.
 * Comments are ignored. `trackedOn(bus, Topics.X, …)` counts as a subscription and `report(Topics.X, …)` as a publish.
 */
class ManifestTruthTest {

    private fun root(): File {
        var dir: File? = File("").absoluteFile
        while (dir != null && !File(dir, "settings.gradle.kts").exists()) dir = dir.parentFile
        return dir ?: error("no repository root")
    }

    private fun stripComments(text: String): String =
        text.replace(Regex("/\\*.*?\\*/", RegexOption.DOT_MATCHES_ALL), "").replace(Regex("//[^\\n]*"), "")

    private val topicsText by lazy {
        File(root(), "kernel/src/main/kotlin/com/eevdf/kernel/event-bus/topics.kt").readText()
    }

    private val requestTopics: Set<String> by lazy {
        Regex("val ([A-Z_0-9]+)\\s*=\\s*RequestTopic<").findAll(topicsText).map { it.groupValues[1] }.toSet()
    }

    private val allTopics: Set<String> by lazy {
        Regex("val ([A-Z_0-9]+)\\s*=\\s*(?:Request)?Topic<").findAll(topicsText).map { it.groupValues[1] }.toSet()
    }

    private fun call(verb: String) =
        Regex("$verb\\(\\s*(?:bus\\s*,\\s*)?(?:com\\.eevdf\\.kernel\\.eventbus\\.)?Topics\\.([A-Z_0-9]+)")

    private val publishCall   = call("(?:\\.publish|\\breport)")
    private val subscribeCall = call("(?:\\.subscribe|\\.trackedOn)")
    private val askCall       = call("\\.request")
    private val answerCall    = call("\\.respondTo")

    private fun names(regex: Regex, text: String): Set<String> =
        regex.findAll(text).map { it.groupValues[1] }.filter { it in allTopics }.toSet()

    /** The `Topics.X` names inside the declaration `override val <name> … = setOf(…)`, comments removed. */
    private fun declared(manifest: String, name: String): Set<String> {
        val start = Regex("override val $name\\b").find(manifest) ?: return emptySet()
        val rest = manifest.substring(start.range.first + 1)
        val next = Regex("\\n\\s*(override |fun )").find(rest)
        val region = if (next == null) rest else rest.substring(0, next.range.first)
        return Regex("Topics\\.([A-Z_0-9]+)").findAll(region).map { it.groupValues[1] }.toSet()
    }

    /** The text of the declaration `override val <name> … = setOf(…)`, comments removed (empty when there is none). */
    private fun declaredText(manifest: String, name: String): String {
        val start = Regex("override val $name\\b").find(manifest) ?: return ""
        val rest = manifest.substring(start.range.first + 1)
        val next = Regex("\\n\\s*(override |fun )").find(rest)
        return if (next == null) rest else rest.substring(0, next.range.first)
    }

    private fun sources(capability: File): List<File> =
        File(capability, "src/main").walkTopDown()
            .filter { it.isFile && it.extension == "kt" && it.name != "manifest.kt" }.toList()

    @Test
    fun `every capability manifest declares what its code publishes, subscribes, asks and answers`() {
        val capabilities = File(root(), "capabilities").listFiles { f -> f.isDirectory }!!.sortedBy { it.name }
        val failures = mutableListOf<String>()
        var manifests = 0
        for (capability in capabilities) {
            val manifestFile = File(capability, "src/main").walkTopDown().firstOrNull { it.name == "manifest.kt" } ?: continue
            manifests++
            val manifest = stripComments(manifestFile.readText())
            val code = sources(capability).joinToString("\n") { stripComments(it.readText()) }
            val checks = listOf(
                "publishes"  to names(publishCall, code).filter { it !in requestTopics },
                "subscribes" to names(subscribeCall, code).filter { it !in requestTopics },
                "asks"       to names(askCall, code).filter { it in requestTopics },
                "answers"    to names(answerCall, code).filter { it in requestTopics },
            )
            for ((set, used) in checks) {
                val missing = used.toSet() - declared(manifest, set)
                if (missing.isNotEmpty()) failures += "${capability.name}: $set is missing ${missing.sorted().joinToString()}"
            }
        }
        assertTrue("no manifests found", manifests >= 25)
        assertTrue("Manifests that disagree with their code:\n" + failures.joinToString("\n"), failures.isEmpty())
    }

    private val addressLiteral = Regex("Address\\(\\s*\"([^\"]+)\"\\s*,\\s*\"([^\"]+)\"(?:\\s*,\\s*\"([^\"]+)\")?\\s*\\)")

    private fun addresses(text: String): Set<String> =
        addressLiteral.findAll(text).map { m -> m.groupValues.drop(1).filter { it.isNotEmpty() }.joinToString("/") }.toSet()

    @Test
    fun `every packet-network address a capability uses is declared in its manifest as calls, serves or joins`() {
        val failures = mutableListOf<String>()
        for (capability in File(root(), "capabilities").listFiles { f -> f.isDirectory }!!.sortedBy { it.name }) {
            val manifestFile = File(capability, "src/main").walkTopDown().firstOrNull { it.name == "manifest.kt" } ?: continue
            val manifest = stripComments(manifestFile.readText())
            val used = addresses(sources(capability).joinToString("\n") { stripComments(it.readText()) })
            val declared = addresses(declaredText(manifest, "calls") + declaredText(manifest, "serves") + declaredText(manifest, "joins"))
            for (a in used - declared) failures += "${capability.name}: uses $a but its manifest does not declare it in calls, serves or joins"
        }
        assertTrue(failures.joinToString("\n"), failures.isEmpty())
    }

    private val nodeLiteral = Regex("Node\\(\\s*\"([^\"]+)\"\\s*,\\s*\"([^\"]+)\"(?:\\s*,\\s*\"([^\"]+)\")?\\s*\\)")
    private val lineFile = Regex("(?:AlarmLine|ClaimLine)\\(\\s*[\\w.]+\\s*,\\s*\"([^\"]+)\"(?:\\s*,\\s*\"([^\"]+)\")?")
    private val serveFile = Regex("\\.serve\\(\\s*\\w+\\s*,\\s*\"([^\"]+)\"")

    /** The folder holding the capability's `manifest.kt`: its router, and the top folder whose files have no switch. */
    private fun routerDir(capability: File): File? =
        File(capability, "src/main").walkTopDown().firstOrNull { it.name == "manifest.kt" }?.parentFile

    /** Where [fileName] sits relative to the router folder: "" for the top folder, "logic" for `logic/`, null when there is no such file. */
    private fun folderOf(capability: File, fileName: String): String? {
        val top = routerDir(capability) ?: return null
        val found = sources(capability).firstOrNull { it.name == fileName } ?: return null
        return found.parentFile.relativeTo(top).path.replace(File.separatorChar, '/')
    }

    @Test
    fun `every node, endpoint file and switch is a real file or folder, and a sender in a sub-folder names that folder's switch`() {
        val failures = mutableListOf<String>()
        for (capability in File(root(), "capabilities").listFiles { f -> f.isDirectory }!!.sortedBy { it.name }) {
            val top = routerDir(capability) ?: continue
            val manifest = stripComments(File(top, "manifest.kt").readText())
            val code = sources(capability).joinToString("\n") { stripComments(it.readText()) }
            val name = capability.name
            for (m in nodeLiteral.findAll(code)) {
                if (m.groupValues[1] != declaredId(manifest)) failures += "$name: node ${m.value} names another capability's service"
                val switch = m.groupValues[2].takeIf { m.groupValues[3].isNotEmpty() } ?: ""
                val file = m.groupValues[3].ifEmpty { m.groupValues[2] }
                val where = folderOf(capability, file)
                if (where == null) failures += "$name: node ${m.value} names $file, which is not a file of this capability"
                else if (where != switch) failures += "$name: node ${m.value}: $file is in '${where.ifEmpty { "the top folder" }}', so its switch must be '$where'"
            }
            for (m in lineFile.findAll(code)) {
                // `ClaimLine(net, "file.kt")` is a top folder file; `ClaimLine(net, "folder", "file.kt")` names its folder's switch.
                val switch = m.groupValues[1].takeIf { m.groupValues[2].isNotEmpty() } ?: ""
                val file = m.groupValues[2].ifEmpty { m.groupValues[1] }
                val where = folderOf(capability, file)
                if (where == null) failures += "$name: a node sends from $file, which is not a file of this capability"
                else if (where != switch) failures += "$name: $file is in '${where.ifEmpty { "the top folder" }}', so its switch must be '$where'"
            }
            for (file in serveFile.findAll(code).map { it.groupValues[1] }.toSet()) {
                if (folderOf(capability, file) == null) failures += "$name: an endpoint names $file, which is not a file of this capability"
            }
            for (key in Regex("\"([\\w-]+)\"\\s+to\\s+setOf").findAll(declaredText(manifest, "switchCalls")).map { it.groupValues[1] }) {
                if (!File(top, "$key/$key-switch.kt").exists()) failures += "$name: switchCalls names '$key', but $key/$key-switch.kt does not exist"
            }
            // A packet inside one capability (7.40.0) never passes the router, so its own addresses need no `calls` entry.
            val own = addresses(declaredText(manifest, "switchCalls")).filter { it.startsWith("${declaredId(manifest)}/") }.toSet()
            val missing = addresses(declaredText(manifest, "switchCalls")) - addresses(declaredText(manifest, "calls")) - own
            for (a in missing) failures += "$name: switchCalls lists $a but calls does not"
        }
        // An address with a switch must name a real folder of the destination, with its switch file.
        for (capability in File(root(), "capabilities").listFiles { f -> f.isDirectory }!!) {
            val code = sources(capability).joinToString("\n") { stripComments(it.readText()) }
            for (address in addresses(code)) {
                val parts = address.split("/")
                if (parts.size != 3 || parts[0] == "group") continue
                val destination = File(root(), "capabilities/${parts[0]}")
                val top = routerDir(destination)
                if (top == null || !File(top, "${parts[1]}/${parts[1]}-switch.kt").exists()) {
                    failures += "${capability.name}: $address names switch '${parts[1]}', but ${parts[0]} has no ${parts[1]}/${parts[1]}-switch.kt"
                }
            }
        }
        assertTrue(failures.joinToString("\n"), failures.isEmpty())
    }

    private fun declaredId(manifest: String): String =
        Regex("override val capabilityId\\s*=\\s*\"([^\"]+)\"").find(manifest)?.groupValues?.get(1) ?: ""

    @Test
    fun `a request topic is never declared as an event and an event never as a request`() {
        val problems = mutableListOf<String>()
        File(root(), "capabilities").walkTopDown().filter { it.name == "manifest.kt" }.forEach { file ->
            val manifest = stripComments(file.readText())
            for (set in listOf("publishes", "subscribes")) {
                val wrong = declared(manifest, set).filter { it in requestTopics }
                if (wrong.isNotEmpty()) problems += "${file.parentFile.name}: $set holds request topics ${wrong.joinToString()}"
            }
            for (set in listOf("asks", "answers")) {
                val wrong = declared(manifest, set).filter { it !in requestTopics }
                if (wrong.isNotEmpty()) problems += "${file.parentFile.name}: $set holds event topics ${wrong.joinToString()}"
            }
        }
        assertTrue(problems.joinToString("\n"), problems.isEmpty())
    }

    @Test
    fun `composition hands the bus every capability's manifest`() {
        // By the list, or by the capability itself in its `<name>-bindings.kt` (7.90.0), whose last use of the name ends a line.
        val listed = File(root(), "composition/src/main/kotlin/com/eevdf/composition/all-manifests.kt").readText() +
            File(root(), "capabilities").walkTopDown().filter { it.name.endsWith("-bindings.kt") && "@IntoSet" in it.readText() }.joinToString("") { it.readText().replace("Manifest\n", "Manifest,\n") }
        val missing = File(root(), "capabilities").walkTopDown().filter { it.name == "manifest.kt" }.mapNotNull { file ->
            Regex("object (\\w+) : CapabilityManifest").find(file.readText())?.groupValues?.get(1)
        }.filter { !Regex("\\b$it,").containsMatchIn(listed) }.toList()
        assertTrue("Neither in AllManifests nor handed over by itself: $missing", missing.isEmpty())
    }
}
