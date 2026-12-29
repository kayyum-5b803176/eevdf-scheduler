package com.eevdf.capabilities.designsystem.screens

/** One thing on a screen: a catalog component with its fields. */
class Node(val type: String, val props: Map<String, String>, val lists: Map<String, List<String>>, val items: List<Node>) {
    val id: String? get() = props["id"]
    fun text(name: String): String? = props[name]
    fun list(name: String): List<String> = lists[name] ?: emptyList()
}

class TabDef(val label: String, val items: List<Node>)

/**
 * One entry of a screen's `toolbar`: an [action] (a button shown in the bar; [kind] says which: `filter` runs on a tap and
 * has a count badge, `hold` runs when it is held and a tap only shows its label) or an `item` of the overflow menu. [label] is its text (the action's accessibility text).
 */
class ToolbarEntry(
    val type: String, val id: String, val label: String, val kind: String? = null, val icon: String? = null,
    /** A drawable instead of an [icon] name, for an entry that another capability plugged in (7.90.0); 0 for none. */
    val iconRes: Int = 0,
)

/** A whole screen: a title, either tabs or a plain body, an optional toolbar menu and an optional bar of buttons. */
class ScreenDef(
    val id: String, val title: String, val tabs: List<TabDef>, val body: List<Node>, val bar: List<Node> = emptyList(),
    val toolbar: List<ToolbarEntry> = emptyList(),
) {
    /**
     * This screen with entries that are not in its file, from the slots of its capability (7.90.0): [toolbar] after the file's own, and
     * [rows] at the end of the tab named [tab].
     */
    fun plus(toolbar: List<ToolbarEntry> = emptyList(), tab: String = "", rows: List<Node> = emptyList()): ScreenDef = ScreenDef(
        id, title, tabs.map { if (it.label == tab) TabDef(it.label, it.items + rows) else it }, body, bar, this.toolbar + toolbar,
    )

    /** Every node, in order, including those inside sections. */
    fun allNodes(): List<Node> {
        val out = ArrayList<Node>()
        fun walk(list: List<Node>) { for (n in list) { out += n; walk(n.items) } }
        walk(body)
        tabs.forEach { walk(it.items) }
        walk(bar)
        return out
    }
}

/** A screen file that does not follow the catalog. [problems] says everything wrong at once, each with where. */
class ScreenException(val problems: List<String>) : Exception(problems.joinToString("\n"))

/**
 * Reads a screen file and checks it against the [Catalog]. The same code runs in the app (a bad file stops that screen
 * with the full list of problems) and in the unit test that checks every screen file in the repository.
 */
object Screens {

    fun parse(text: String): ScreenDef {
        val problems = ArrayList<String>()
        val def = build(text, problems)
        if (problems.isNotEmpty() || def == null) throw ScreenException(problems.ifEmpty { listOf("the screen could not be read") })
        return def
    }

    /** Everything wrong with [text], or an empty list when it is a valid screen. */
    fun problems(text: String): List<String> {
        val problems = ArrayList<String>()
        build(text, problems)
        return problems
    }

    /** Words that describe looks. A screen never says them; the design system decides. */
    private val LOOKS = setOf(
        "width", "height", "color", "colour", "size", "margin", "padding", "font", "style", "dp", "sp",
        "background", "bg", "weight", "gravity", "align", "icon", "image", "drawable", "textsize", "bold",
    )

    private val ID = Regex("[a-z][a-z0-9-]*")

    private fun build(text: String, problems: MutableList<String>): ScreenDef? {
        val root = try {
            Yaml.parse(text)
        } catch (e: YamlException) {
            problems += e.message ?: "unreadable"
            return null
        }
        if (root !is Map<*, *>) { problems += "the file must be a mapping with 'screen', 'title' and 'body' or 'tabs'"; return null }
        val ids = HashSet<String>()
        val toggles = HashSet<String>()
        val hosts = HashSet<String>()   // toggles and menus: the cards a field can live in
        val showIfs = ArrayList<Pair<String, String>>()   // path to the reference

        for (key in root.keys) {
            if (key !in setOf("screen", "title", "tabs", "body", "bar", "toolbar")) problems += unknown("", key.toString(), listOf("screen", "title", "tabs", "body", "bar", "toolbar"))
        }
        val id = root["screen"] as? String
        if (id == null || !ID.matches(id)) problems += "screen: a name is required (lower-case letters, digits and '-')"
        val title = (root["title"] as? String)?.takeIf { it.isNotBlank() }
        if (title == null) problems += "title: required"
        val hasTabs = root.containsKey("tabs")
        val hasBody = root.containsKey("body")
        if (hasTabs == hasBody) problems += "give either 'tabs' or 'body', exactly one"

        fun nodes(raw: Any?, path: String, insideSection: Boolean): List<Node> {
            val list = raw as? List<*>
            if (list == null) { problems += "$path: must be a list"; return emptyList() }
            val out = ArrayList<Node>()
            list.forEachIndexed { index, element ->
                val at = "$path[$index]"
                val (type, value) = when (element) {
                    is String -> element to null
                    is Map<*, *> -> {
                        if (element.size != 1) { problems += "$at: one component per list entry, written as '- type: …'"; return@forEachIndexed }
                        element.keys.first().toString() to element.values.first()
                    }
                    else -> { problems += "$at: expected a component such as '- toggle: …'"; return@forEachIndexed }
                }
                val spec = Catalog.spec(type)
                if (spec == null) {
                    problems += "$at: unknown component '$type' (known: ${Catalog.components.joinToString { it.type }})"
                    return@forEachIndexed
                }
                val where = "$at.$type"
                if (type == "list" && insideSection) problems += "$where: a list fills its tab; it cannot be inside a section"
                val raws: Map<*, *> = when {
                    value == null -> emptyMap<Any?, Any?>()
                    value is Map<*, *> -> value
                    spec.shorthand != null && value !is List<*> -> mapOf(spec.shorthand to value)
                    else -> { problems += "$where: expected fields such as { ${spec.fields.firstOrNull()?.name ?: "…"}: … }"; return@forEachIndexed }
                }
                val props = LinkedHashMap<String, String>()
                val lists = LinkedHashMap<String, List<String>>()
                var items: List<Node> = emptyList()
                for ((k, v) in raws) {
                    val name = k.toString()
                    if (name == "items" && spec.container) {
                        if (insideSection) problems += "$where.items: a section cannot hold another section"
                        items = nodes(v, "$where.items", insideSection = true)
                        continue
                    }
                    val field = spec.field(name)
                    if (field == null) {
                        problems += if (name.lowercase() in LOOKS) {
                            "$where.$name: screens say what something is, not how it looks; the design system decides that"
                        } else unknown(where, name, spec.fields.map { it.name } + if (spec.container) listOf("items") else emptyList())
                        continue
                    }
                    when (field.kind) {
                        Kind.TEXT_LIST -> {
                            val l = v as? List<*>
                            if (l == null || l.any { it == null || it is Map<*, *> || it is List<*> }) problems += "$where.$name: must be a list of text"
                            else lists[name] = l.map { it.toString() }
                        }
                        else -> {
                            if (v == null || v is Map<*, *> || v is List<*>) { problems += "$where.$name: must be text"; continue }
                            val s = v.toString()
                            props[name] = s
                            when (field.kind) {
                                Kind.ID -> {
                                    if (!ID.matches(s)) problems += "$where.$name: '$s' is not a valid id (lower-case letters, digits and '-')"
                                    else if (!ids.add(s)) problems += "$where.$name: the id '$s' is used twice in this screen"
                                    else if (type == "toggle") { toggles += s; hosts += s } else if (type == "menu") hosts += s
                                }
                                Kind.CHOICE -> if (s !in field.options) problems += "$where.$name: '$s' is not one of ${field.options.joinToString(", ")}"
                                Kind.SHOW_IF -> showIfs += where to s.removePrefix("!")
                                Kind.HOST_REF -> if (s !in hosts) problems += "$where.$name: '$s' is not a toggle or menu written earlier in this screen"
                                else -> {}
                            }
                        }
                    }
                }
                for (f in spec.fields) {
                    if (f.required && f.kind != Kind.TEXT_LIST && props[f.name].isNullOrBlank()) problems += "$where.${f.name}: required"
                    if (f.required && f.kind == Kind.TEXT_LIST && lists[f.name].isNullOrEmpty()) problems += "$where.${f.name}: required (a list with at least one entry)"
                }
                if (type == "slider" || type == "scale") {
                    val lo = props["min"]?.toFloatOrNull()
                    val hi = props["max"]?.toFloatOrNull()
                    val st = props["step"]?.toFloatOrNull()
                    if (props["min"] != null && lo == null) problems += "$where.min: must be a number"
                    if (props["max"] != null && hi == null) problems += "$where.max: must be a number"
                    if (props["step"] != null && (st == null || st <= 0f)) problems += "$where.step: must be a number above 0"
                    if (lo != null && hi != null && lo >= hi) problems += "$where.max: must be above min"
                }
                if (type == "number") {
                    val lo = props["min"]?.toIntOrNull()
                    val hi = props["max"]?.toIntOrNull()
                    if (props["min"] != null && lo == null) problems += "$where.min: must be a whole number"
                    if (props["max"] != null && hi == null) problems += "$where.max: must be a whole number"
                    if (lo != null && hi != null && lo >= hi) problems += "$where.max: must be above min"
                }
                if (props["of"] != null && props["help"] != null) {
                    problems += "$where.help: the field sits in another card; put the explanation on that card"
                }
                if (type == "text" && props["keys"] != null && props["keys"] !in setOf("text", "number")) {
                    problems += "$where.keys: must be text or number"
                }
                if (spec.container && items.isEmpty() && !raws.containsKey("items")) problems += "$where.items: required"
                out += Node(type, props, lists, items)
            }
            return out
        }

        // The toolbar: `- action: { id, kind, label, icon? }` (a button in the bar, tapped for the kind filter and held for the kind hold; `icon` is filter, the default, layers, sort or power) and `- item: { id, label }` (the overflow menu).
        fun toolbarEntries(raw: Any?): List<ToolbarEntry> {
            val list = raw as? List<*>
            if (list == null) { problems += "toolbar: must be a list"; return emptyList() }
            val out = ArrayList<ToolbarEntry>()
            list.forEachIndexed { index, element ->
                val at = "toolbar[$index]"
                val entry = element as? Map<*, *>
                if (entry == null || entry.size != 1) { problems += "$at: one entry written as '- action: …' or '- item: …'"; return@forEachIndexed }
                val type = entry.keys.first().toString()
                val fields = entry.values.first() as? Map<*, *>
                if (type != "action" && type != "item") { problems += "$at: unknown '$type' (known: action, item)"; return@forEachIndexed }
                if (fields == null) { problems += "$at.$type: expected fields such as { id: …, label: … }"; return@forEachIndexed }
                val known = if (type == "action") listOf("id", "kind", "label", "icon") else listOf("id", "label")
                for (k in fields.keys) if (k.toString() !in known) problems += unknown("$at.$type", k.toString(), known)
                val entryId = fields["id"]?.toString()
                val label = fields["label"]?.toString()?.takeIf { it.isNotBlank() }
                val kind = fields["kind"]?.toString()
                if (entryId == null || !ID.matches(entryId)) problems += "$at.$type.id: required (lower-case letters, digits and '-')"
                else if (!ids.add(entryId)) problems += "$at.$type.id: the id '$entryId' is used twice in this screen"
                if (label == null) problems += "$at.$type.label: required"
                if (type == "action" && kind !in setOf("filter", "hold")) problems += "$at.action.kind: required, one of filter, hold"
                val icon = fields["icon"]?.toString()
                if (icon != null && (type != "action" || icon !in setOf("filter", "layers", "sort", "power"))) problems += "$at.$type.icon: only an action takes one, and it is one of filter, layers, sort, power"
                if (entryId != null && label != null) out += ToolbarEntry(type, entryId, label, kind, icon)
            }
            return out
        }

        var body: List<Node> = emptyList()
        var tabs: List<TabDef> = emptyList()
        var bar: List<Node> = emptyList()
        var toolbar: List<ToolbarEntry> = emptyList()
        if (root.containsKey("toolbar")) toolbar = toolbarEntries(root["toolbar"])
        if (root.containsKey("bar")) {
            bar = nodes(root["bar"], "bar", insideSection = false)
            bar.forEachIndexed { i, n -> if (n.type != "button") problems += "bar[$i]: only buttons go in the bar, not '${n.type}'" }
        }
        if (hasBody) {
            body = nodes(root["body"], "body", insideSection = false)
            if (body.any { it.type == "list" } && body.size != 1) problems += "body: a list must be the only item of the screen"
        }
        if (hasTabs) {
            val raw = root["tabs"] as? List<*>
            if (raw == null || raw.isEmpty()) problems += "tabs: must be a list with at least one tab"
            else {
                val labels = HashSet<String>()
                tabs = raw.mapIndexedNotNull { i, t ->
                    val at = "tabs[$i]"
                    if (t !is Map<*, *>) { problems += "$at: expected '- label: …' with 'items'"; return@mapIndexedNotNull null }
                    for (k in t.keys) if (k !in setOf("label", "items")) problems += unknown(at, k.toString(), listOf("label", "items"))
                    val label = (t["label"] as? String)?.takeIf { it.isNotBlank() }
                    if (label == null) problems += "$at.label: required" else if (!labels.add(label)) problems += "$at.label: '$label' is used by another tab"
                    val items = nodes(t["items"], "$at.items", insideSection = false)
                    if (items.any { it.type == "list" } && items.size != 1) problems += "$at.items: a list must be the only item of its tab"
                    TabDef(label ?: "", items)
                }
            }
        }
        for ((where, ref) in showIfs) if (ref !in toggles) problems += "$where.showIf: '$ref' is not a toggle in this screen"

        return if (problems.isEmpty()) ScreenDef(id!!, title!!, tabs, body, bar, toolbar) else null
    }

    private fun unknown(where: String, name: String, known: List<String>): String {
        val prefix = if (where.isEmpty()) "" else "$where."
        return "$prefix$name: not a known field (known: ${known.joinToString()})"
    }
}
