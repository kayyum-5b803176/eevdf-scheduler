package com.eevdf.buildlogic

import java.io.File

/**
 * Reads every capability's `manifest.kt` as text (7.90.0): says what does not fit together, and writes the manual of all commands, reports
 * and slots. Text and not compiled code, because it runs before anything is compiled.
 */
class CapabilityCatalog(private val root: File) {

    private class Entry(val name: String, val note: String)
    private class Plugged(val slot: String, val label: String, val answers: String)

    private class Capability(
        val folder: String, val manifestPath: String, val id: String, val short: String, val objectName: String, val about: String,
        val serves: List<Entry>, val calls: List<Entry>, val reports: List<String>, val slots: List<Entry>, val slotCalls: Map<String, List<String>>, val plugs: List<Plugged>, val code: String,
    )

    private val folders: List<File> = File(root, "capabilities").listFiles().orEmpty().filter { File(it, "build.gradle.kts").exists() }.sortedBy { it.name }

    private val multicasts: Map<String, String> by lazy {
        val text = File(root, "kernel/src/main/kotlin/com/eevdf/kernel/network/endpoint.kt").readText()
        Regex("""val ([A-Z_0-9]+) = Multicast\("([^"]+)"(?:, "([^"]+)")?""").findAll(text)
            .associate { m -> m.groupValues[1] to m.groupValues.drop(2).filter { it.isNotEmpty() }.joinToString(".") }
    }

    private val capabilities: List<Capability> by lazy { folders.mapNotNull { read(it) } }

    private fun read(folder: File): Capability? {
        val sources = File(folder, "src/main").walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()
        val file = sources.firstOrNull { it.name == "manifest.kt" } ?: return null
        val text = file.readText()
        val declaration = Regex("""object (\w+) : CapabilityManifest""").find(text) ?: return null
        return Capability(
            folder = folder.name,
            manifestPath = file.relativeTo(root).path.replace(File.separatorChar, '/'),
            id = Regex("""override val capabilityId\s*=\s*"([^"]+)"""").find(text)?.groupValues?.get(1).orEmpty(),
            short = Regex("""override val shortName\s*=\s*"([^"]+)"""").find(text)?.groupValues?.get(1).orEmpty(),
            objectName = declaration.groupValues[1],
            about = about(text.substring(0, declaration.range.first)),
            serves = addresses(section(text, "serves")),
            calls = addresses(section(text, "calls")),
            reports = Regex("""Multicasts\.([A-Z_0-9]+)""").findAll(noComments(section(text, "multicastPublishes"))).map { multicasts[it.groupValues[1]] ?: it.groupValues[1] }.distinct().toList(),
            slots = Regex(""""([^"]+)"\s+to\s+"([^"]+)"""").findAll(noComments(section(text, "slots"))).map { Entry(it.groupValues[1], it.groupValues[2]) }.toList(),
            slotCalls = Regex(""""([^"]+)"\s+to\s+setOf\(([^)]*)\)""").findAll(noComments(section(text, "slotCalls")))
                .associate { m -> m.groupValues[1] to Regex(""""([^"]+)"""").findAll(m.groupValues[2]).map { it.groupValues[1] }.toList() },
            plugs = Regex("""Plug\(\s*(?:slot\s*=\s*)?"([^"]+)",\s*(?:label\s*=\s*)?"([^"]+)"([^\n]*)""").findAll(noComments(section(text, "plugs")))
                .map { m -> Plugged(m.groupValues[1], m.groupValues[2], Regex("""answers\s*=\s*"([^"]+)"""").find(m.groupValues[3])?.groupValues?.get(1).orEmpty()) }.toList(),
            code = sources.filter { it != file }.joinToString("\n") { noComments(it.readText()) },
        )
    }

    /** The text of `override val <name> …`, up to the next member. */
    private fun section(text: String, name: String): String {
        val start = Regex("""\n    override val $name\b""").find(text) ?: return ""
        val rest = text.substring(start.range.last)
        val end = Regex("""\n    (?:override |fun |private |/\*\*)|\n}""").find(rest) ?: return rest
        return rest.substring(0, end.range.first)
    }

    private fun noComments(text: String) = text.replace(Regex("""/\*.*?\*/""", RegexOption.DOT_MATCHES_ALL), "").replace(Regex("""(?<!:)//[^\n]*"""), "")

    /** `Address("a", "b", "c.d")   // note`; without a note of its own, the comment right above it. */
    private fun addresses(section: String): List<Entry> = section.lines().let { lines -> lines.indices.filter { !lines[it].trim().startsWith("//") }.flatMap { i ->
        val line = lines[i]
        val above = lines.subList(0, i).takeLastWhile { it.trim().startsWith("//") }.joinToString(" ") { it.trim().removePrefix("//").trim() }
        val note = line.substringAfter("//", above).trim().replace(Regex("""^\d+\.\d+\.\d+: """), "")
        Regex("""Address\(((?:"[^"]+"(?:,\s*)?)+)\)""").findAll(line.substringBefore("//")).map { m ->
            Entry(Regex(""""([^"]+)"""").findAll(m.groupValues[1]).joinToString("/") { it.groupValues[1] }, note)
        }.toList()
    } }

    /** The first paragraph of the comment right before the declaration. */
    private fun about(before: String): String {
        val start = before.trimEnd().takeIf { it.endsWith("*/") }?.lastIndexOf("/**") ?: return ""
        return before.substring(start).removePrefix("/**").substringBeforeLast("*/").lines().map { it.trim().removePrefix("*").trim() }
            .dropWhile { it.isEmpty() }.takeWhile { it.isNotEmpty() }.joinToString(" ")
    }

    // ── What does not fit ─────────────────────────────────────────────────────

    /** Everything wrong, each with its file; empty when all fits. */
    fun problems(): List<String> {
        val out = ArrayList<String>()
        val byHand = File(root, "composition/src/main/kotlin/com/eevdf/composition/all-manifests.kt").readText()
        for (folder in folders) if (capabilities.none { it.folder == folder.name }) out += "capabilities/${folder.name}: it has no manifest.kt with `object … : CapabilityManifest`"

        val served = capabilities.flatMap { c -> c.serves.map { it.name to c } }
        val slots = capabilities.flatMap { c -> c.slots.map { it.name to c } }
        for ((name, all) in served.groupBy({ it.first }, { it.second })) if (all.size > 1) out += "${all[1].manifestPath}: \"$name\" is already offered by ${all[0].id}"
        for ((name, all) in slots.groupBy({ it.first }, { it.second })) if (all.size > 1) out += "${all[1].manifestPath}: the slot \"$name\" already belongs to ${all[0].id}"

        val servedNames = served.map { it.first }.toSet()
        val slotCalls = capabilities.flatMap { it.slotCalls.entries }.associate { it.key to it.value }
        val slotNames = slots.map { it.first }.toSet()
        for (c in capabilities) {
            if (c.id != c.folder) out += "${c.manifestPath}: capabilityId is \"${c.id}\", but the folder is \"${c.folder}\""
            for (e in c.serves) {
                if (!e.name.startsWith("${c.id}/")) out += "${c.manifestPath}: \"${e.name}\" is offered, but its first part must be \"${c.id}\""
                else if ("\"${e.name.substringAfterLast('/')}\"" !in c.code) out += "${c.manifestPath}: \"${e.name}\" is offered, but no code of this capability answers it"
            }
            for (e in c.calls) if (!e.name.startsWith("group/") && e.name !in servedNames) out += "${c.manifestPath}: it calls \"${e.name}\", which nobody offers." + similar(e.name, servedNames)
            for (p in c.plugs) {
                val asked = slotCalls[p.slot].orEmpty()
                if (asked.isNotEmpty() && p.answers != c.id) out += "${c.manifestPath}: the slot \"${p.slot}\" asks for commands, so its plug needs answers = \"${c.id}\""
                for (command in asked) if (c.serves.none { it.name == "${c.id}/$command" }) out += "${c.manifestPath}: who plugs into \"${p.slot}\" must offer \"${c.id}/$command\" too"
            }
            // A connection's bytes are a stream, which no message can carry.
            if (c.serves.any { it.name == "${c.id}/connection.start" } && !Regex("""\):\s*ConnectionSource\b""").containsMatchIn(c.code)) out += "${c.manifestPath}: it offers \"${c.id}/connection.start\", so its bindings must hand over a ConnectionSource; copy capabilities/bluetooth/…/bluetooth-bindings.kt"
            for (p in c.plugs) if (p.slot !in slotNames) out += "${c.manifestPath}: the slot \"${p.slot}\" does not exist." + similar(p.slot, slotNames)
            val listed = Regex("""\b${c.objectName},""").containsMatchIn(byHand)
            val handedOver = "@IntoSet" in c.code && Regex("""\b${c.objectName}\b""").containsMatchIn(c.code)
            if (!listed && !handedOver) out += "${c.manifestPath}: nothing hands it to the app. Give it a ${c.folder}-bindings.kt, as scripts/new_capability.sh writes it"
            if (listed && handedOver) out += "${c.manifestPath}: it hands itself over, so take it out of all-manifests.kt"
        }
        return out
    }

    private fun similar(name: String, known: Set<String>): String {
        val best = known.minByOrNull { distance(name, it) } ?: return ""
        return if (distance(name, best) <= name.length / 3) " Did you mean \"$best\"?" else ""
    }

    private fun distance(a: String, b: String): Int {
        var row = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            val next = IntArray(b.length + 1)
            next[0] = i
            for (j in 1..b.length) next[j] = minOf(next[j - 1] + 1, row[j] + 1, row[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
            row = next
        }
        return row[b.length]
    }

    // ── The manual ────────────────────────────────────────────────────────────

    fun manual(): String = buildString {
        appendLine("# All capabilities: slots, commands and reports")
        appendLine()
        appendLine("Written by the build from every `manifest.kt`; do not edit it. How to add a capability: `ADDING_A_FEATURE.md`.")
        appendLine()
        appendLine("## Slots: where you can plug in")
        appendLine()
        appendLine("Put a `Plug(\"<slot>\", …)` into `plugs` of your manifest. The owner of the slot is not changed.")
        appendLine()
        appendLine("| Slot | What a plug does there | Offered by | Used by |")
        appendLine("|---|---|---|---|")
        for (c in capabilities) for (s in c.slots) {
            val users = capabilities.filter { o -> o.plugs.any { it.slot == s.name } }.joinToString { it.id }
            val asked = c.slotCalls[s.name].orEmpty().let { all -> if (all.isEmpty()) "" else "; needs the commands " + all.joinToString { "`$it`" } }
            appendLine("| `${s.name}` | ${cell(s.note)}$asked | ${c.id} | ${users.ifEmpty { "nobody yet" }} |")
        }
        appendLine()
        appendLine("## Capabilities")
        for (c in capabilities) {
            appendLine()
            appendLine("### ${c.id}")
            if (c.about.isNotEmpty()) { appendLine(); appendLine(c.about.replace(Regex("""\[([^\]]+)]"""), "`$1`")) }
            // An address with a folder in the middle is a message inside the capability.
            val commands = c.serves.filter { e -> e.name.count { it == '/' } == 1 }
            if (commands.isNotEmpty()) {
                appendLine()
                appendLine("| Command | In the bus log | What it does | Called by |")
                appendLine("|---|---|---|---|")
                for (e in commands) {
                    val callers = capabilities.filter { o -> o != c && (o.calls.any { it.name == e.name } || c.plugs.any { p -> p.answers == c.id && e.name.substringAfterLast('/') in o.slotCalls[p.slot].orEmpty() }) }.joinToString { it.id }
                    appendLine("| `${e.name}` | `${c.short}.${e.name.substringAfterLast('/')}` | ${cell(e.note)} | ${callers.ifEmpty { "-" }} |")
                }
            }
            if (c.reports.isNotEmpty()) { appendLine(); appendLine("Reports: " + c.reports.joinToString { "`$it`" }) }
            if (c.plugs.isNotEmpty()) { appendLine(); appendLine("Plugs in: " + c.plugs.joinToString { "\"${it.label}\" into `${it.slot}`" }) }
        }
    }

    private fun cell(text: String) = text.replace("|", "\\|")
}
