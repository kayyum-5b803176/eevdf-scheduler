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

    // ── Names (docs/manual/NAMES.md) ──────────────────────────────────────────

    private val shorts: Map<String, String> by lazy { capabilities.associate { it.id to it.short.ifEmpty { it.id } } }

    /** The one name of a message, as everywhere: owner, thing, action, with dots. A folder in the address is a place and no part of it. */
    private fun name(address: String): String = address.substringBefore('/').let { owner -> (if (owner == "group") "" else (shorts[owner] ?: owner) + ".") + address.substringAfterLast('/') }

    private val actions: List<String> by lazy {
        val text = File(root, "kernel/src/main/kotlin/com/eevdf/kernel/network/endpoint.kt").readText()
        Regex("""\n    ([A-Z]+)[,;]""").findAll(text.substringAfter("enum class Action {").substringBefore("val word")).map { it.groupValues[1].lowercase() }.toList()
    }

    /** What is wrong with the name of the served [address]; null when it follows the rules. */
    private fun misnamed(owner: String, address: String): String? {
        val endpoint = address.substringAfterLast('/')
        val parts = endpoint.split('.')
        val whole = "$owner.$endpoint"
        return when {
            !Regex("[a-z.-]+").matches(endpoint) || parts.size > 2 || parts.any { it.isEmpty() || it.length > 24 } ->
                "\"$whole\" is not a name. Write owner.thing.action with a-z and -, at most 24 letters in a part"
            parts.last() !in actions -> "\"$whole\" ends with \"${parts.last()}\", which is not in the list. Use one of: ${actions.joinToString()}"
            parts.size == 2 && parts[0] == owner && parts[1] != "changed" -> "\"$whole\" repeats the owner. Write \"$owner.${parts[1]}\""
            else -> null
        }
    }

    /** The commands between capabilities, which others rely on. One with a folder is a message inside the capability, unless another one calls it. */
    private fun commands(c: Capability) = c.serves.filter { e -> !e.name.endsWith(".changed") && (e.name.count { it == '/' } == 1 || capabilities.any { o -> o != c && o.calls.any { it.name == e.name } }) }

    private val manualFile = File(root, "docs/manual/CAPABILITIES.md")

    /** The names of the manual that was written by the last good build. */
    private fun namesBefore(): Set<String> = if (!manualFile.exists()) emptySet()
        else manualFile.readText().substringAfter("## Capabilities", "").lines().mapNotNull { Regex("""^\| `([a-z.-]+)` \|""").find(it)?.groupValues?.get(1) }.toSet()

    private fun retired(): Set<String> = File(root, "docs/manual/RETIRED-NAMES.md").takeIf { it.exists() }?.readLines().orEmpty()
        .mapNotNull { Regex("""^\| `([a-z.-]+)` \|""").find(it)?.groupValues?.get(1) }.toSet()

    // ── What does not fit ─────────────────────────────────────────────────────

    /** Everything wrong, each with its file; empty when all fits. */
    fun problems(): List<String> {
        val out = ArrayList<String>()
        val byHand = File(root, "composition/src/main/kotlin/com/eevdf/composition/all-manifests.kt").readText()
        for (folder in folders) if (capabilities.none { it.folder == folder.name }) out += "capabilities/${folder.name}: it has no manifest.kt with `object … : CapabilityManifest`"

        val served = capabilities.flatMap { c -> c.serves.map { it.name to c } }
        val slots = capabilities.flatMap { c -> c.slots.map { it.name to c } }
        for ((address, all) in served.groupBy({ it.first }, { it.second })) if (all.size > 1) out += "${all[1].manifestPath}: \"${name(address)}\" is already offered by ${all[0].id}"
        for ((short, all) in capabilities.filter { it.short.isNotEmpty() }.groupBy { it.short }) if (all.size > 1) out += "${all[1].manifestPath}: the owner \"$short\" is already ${all[0].id}"
        val now = capabilities.flatMap { commands(it) }.map { name(it.name) }.toSet()
        val retired = retired()
        for (gone in namesBefore() - now - retired) out += "\"$gone\" is gone. A name is permanent: bring it back, or, if the owner of the app agrees, put it into docs/manual/RETIRED-NAMES.md"
        for (again in now intersect retired) out += "\"$again\" is in docs/manual/RETIRED-NAMES.md and may not be used again"
        for ((name, all) in slots.groupBy({ it.first }, { it.second })) if (all.size > 1) out += "${all[1].manifestPath}: the slot \"$name\" already belongs to ${all[0].id}"

        val servedNames = served.map { it.first }.toSet()
        val slotCalls = capabilities.flatMap { it.slotCalls.entries }.associate { it.key to it.value }
        val slotNames = slots.map { it.first }.toSet()
        for (c in capabilities) {
            if (c.id != c.folder) out += "${c.manifestPath}: capabilityId is \"${c.id}\", but the folder is \"${c.folder}\""
            for (e in c.serves) {
                misnamed(c.short.ifEmpty { c.id }, e.name)?.let { out += "${c.manifestPath}: $it" }
                if (e.note.isEmpty() && !e.name.endsWith(".changed")) out += "${c.manifestPath}: \"${name(e.name)}\" has no explanation. Write it behind the address:  // what it does"
                if (!e.name.startsWith("${c.id}/")) out += "${c.manifestPath}: \"${name(e.name)}\" is offered here, but it belongs to \"${e.name.substringBefore('/')}\""
                else if ("\"${e.name.substringAfterLast('/')}\"" !in c.code) out += "${c.manifestPath}: \"${name(e.name)}\" is offered, but no code of this capability answers it"
            }
            for (e in c.calls) if (!e.name.startsWith("group/") && e.name !in servedNames) out += "${c.manifestPath}: it calls \"${name(e.name)}\", which nobody offers." + similar(name(e.name), servedNames.map { name(it) }.toSet())
            for (p in c.plugs) {
                val asked = slotCalls[p.slot].orEmpty()
                if (asked.isNotEmpty() && p.answers != c.id) out += "${c.manifestPath}: the slot \"${p.slot}\" asks for commands, so its plug needs answers = \"${c.id}\""
                for (command in asked) if (c.serves.none { it.name == "${c.id}/$command" }) out += "${c.manifestPath}: who plugs into \"${p.slot}\" must offer \"${name("${c.id}/$command")}\" too"
            }
            // A connection's bytes are a stream, which no message can carry.
            if (c.serves.any { it.name == "${c.id}/connection.start" } && !Regex("""\):\s*ConnectionSource\b""").containsMatchIn(c.code)) out += "${c.manifestPath}: it offers \"${name("${c.id}/connection.start")}\", so its bindings must hand over a ConnectionSource; copy capabilities/bluetooth/…/bluetooth-bindings.kt"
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
        appendLine("Written by the build from every `manifest.kt`; do not edit it. How to add a capability: `ADDING_A_FEATURE.md`. How names are made: `NAMES.md`.")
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
            val commands = commands(c)
            if (commands.isNotEmpty()) {
                appendLine()
                appendLine("| Name | In the code | What it does | Called by |")
                appendLine("|---|---|---|---|")
                for (e in commands) {
                    val callers = capabilities.filter { o -> o != c && (o.calls.any { it.name == e.name } || c.plugs.any { p -> p.answers == c.id && e.name.substringAfterLast('/') in o.slotCalls[p.slot].orEmpty() }) }.joinToString { it.id }
                    appendLine("| `${name(e.name)}` | `Address(${e.name.split('/').joinToString { "\"$it\"" }})` | ${cell(e.note)} | ${callers.ifEmpty { "-" }} |")
                }
            }
            val hears = c.serves.map { it.name.substringAfterLast('/') }.filter { it.endsWith(".changed") }.distinct()
            if (hears.isNotEmpty()) { appendLine(); appendLine("Hears: " + hears.joinToString { "`$it`" }) }
            if (c.reports.isNotEmpty()) { appendLine(); appendLine("Reports: " + c.reports.joinToString { "`$it`" }) }
            if (c.plugs.isNotEmpty()) { appendLine(); appendLine("Plugs in: " + c.plugs.joinToString { "\"${it.label}\" into `${it.slot}`" }) }
        }
    }

    private fun cell(text: String) = text.replace("|", "\\|")
}
