package com.eevdf.capabilities.designsystem.screens

/** One part of a card: what it is, the name the code finds it by, and the parts inside it. */
class CardNode(
    val type: String,
    val id: String?,
    val role: String?,
    val start: String,
    val fill: Boolean,
    val icon: String?,
    val tone: String?,
    val label: String?,
    val items: List<CardNode>,
)

/** A card file: the card's own name and id and the parts in order. */
class CardDef(val card: String, val id: String, val parts: List<CardNode>) {
    /** Every part, in order, including those inside others. */
    fun all(): List<CardNode> {
        val out = ArrayList<CardNode>()
        fun walk(list: List<CardNode>) { for (n in list) { out += n; walk(n.items) } }
        walk(parts)
        return out
    }

    /** Every name the code finds a view by, the card itself first. */
    fun ids(): List<String> = listOf(id) + all().mapNotNull { it.id }
}

/** A card file that does not follow the card vocabulary; [problems] says everything wrong at once, each with where. */
class CardException(val problems: List<String>) : Exception(problems.joinToString("\n"))

/**
 * Reads a card file (the task card on the main list). A card file says WHICH parts the card has and in what order, as a
 * screen file does for a screen. How big, what colour and how far apart is the design system's: a card never says it.
 * The same code runs in the app and in the unit test that checks the file in the repository.
 */
object Cards {

    /** What a part can be. `content` is the column that holds the rows; `running` is the bar on the card's left edge. */
    val TYPES = listOf("running", "content", "row", "stack", "text", "bar", "notice", "action", "spacer", "button", "strip")

    /** What the design system knows how to draw for each kind of part. */
    val TEXT_ROLES = listOf("rank", "title", "category", "priority", "pill-dl", "pill-rt", "pill-link", "quota", "slice", "remaining", "metric", "clock", "alert", "notes", "kicker", "headline", "counter", "caption", "lead")
    val ROW_ROLES = listOf("head", "status", "stats", "actions", "buttons")
    val STACK_ROLES = listOf("names", "figures")
    val BAR_ROLES = listOf("task", "quota")
    val BUTTON_ROLES = listOf("outlined", "filled", "tonal", "light", "big-light", "big-outlined")
    val ICONS = listOf("sleep", "wake", "revert", "reset", "toggle", "run", "complete", "delete")
    val TONES = listOf("blue", "violet", "orange", "green", "primary", "error")
    val STARTS = listOf("shown", "gone", "invisible")

    private val NAME = Regex("[A-Za-z][A-Za-z0-9]*")
    private val KEYS = setOf("type", "id", "role", "start", "fill", "icon", "tone", "label", "items")
    private val LOOKS = setOf(
        "width", "height", "color", "colour", "size", "margin", "padding", "font", "style", "dp", "sp",
        "background", "bg", "weight", "gravity", "align", "drawable", "textsize", "bold",
    )

    fun parse(text: String): CardDef {
        val problems = ArrayList<String>()
        val def = build(text, problems)
        if (problems.isNotEmpty() || def == null) throw CardException(problems.ifEmpty { listOf("the card could not be read") })
        return def
    }

    /** Everything wrong with [text], or an empty list when it is a valid card. */
    fun problems(text: String): List<String> {
        val problems = ArrayList<String>()
        build(text, problems)
        return problems
    }

    private fun build(text: String, problems: MutableList<String>): CardDef? {
        val root = try {
            Yaml.parse(text)
        } catch (e: YamlException) {
            problems += e.message ?: "unreadable"
            return null
        }
        if (root !is Map<*, *>) { problems += "the file must be a mapping with 'card', 'id' and 'parts'"; return null }
        for (key in root.keys) if (key !in setOf("card", "id", "parts")) problems += "${key}: not a card field (known: card, id, parts)"
        val card = root["card"] as? String
        if (card == null || !Regex("[a-z][a-z0-9-]*").matches(card)) problems += "card: a name is required (lower-case letters, digits and '-')"
        val id = root["id"] as? String
        if (id == null || !NAME.matches(id)) problems += "id: the card's own name is required (letters and digits)"
        val names = HashSet<String>()
        if (id != null) names += id

        fun parts(raw: Any?, path: String, parent: String?): List<CardNode> {
            val list = raw as? List<*>
            if (list == null) { problems += "$path: must be a list"; return emptyList() }
            val out = ArrayList<CardNode>()
            list.forEachIndexed { index, element ->
                val at = "$path[$index]"
                if (element !is Map<*, *>) { problems += "$at: expected a part such as '{ type: text, id: tvName, role: title }'"; return@forEachIndexed }
                for (key in element.keys) {
                    val k = key.toString()
                    if (k !in KEYS) {
                        problems += if (k.lowercase() in LOOKS) "$at.$k: a card says what a part is, not how it looks; the design system decides that"
                        else "$at.$k: not a card field (known: ${KEYS.joinToString(", ")})"
                    }
                }
                fun str(name: String): String? = element[name]?.let { if (it is Map<*, *> || it is List<*>) null else it.toString() }
                val type = str("type")
                if (type == null || type !in TYPES) {
                    problems += "$at.type: '${type ?: ""}' is not a part (known: ${TYPES.joinToString(", ")})"
                    return@forEachIndexed
                }
                val partId = str("id")
                if (partId != null) {
                    if (!NAME.matches(partId)) problems += "$at.id: '$partId' is not a valid name (letters and digits)"
                    else if (!names.add(partId)) problems += "$at.id: the name '$partId' is used twice in this card"
                }
                val needsId = type in setOf("running", "content", "text", "bar", "notice", "action", "button", "strip")
                if (needsId && partId == null) problems += "$at: a $type needs an id"
                val role = str("role")
                val roles = when (type) {
                    "text" -> TEXT_ROLES; "row" -> ROW_ROLES; "stack" -> STACK_ROLES; "bar" -> BAR_ROLES; "button" -> BUTTON_ROLES; else -> null
                }
                if (roles != null) {
                    if (role == null) problems += "$at.role: required for a $type (${roles.joinToString(", ")})"
                    else if (role !in roles) problems += "$at.role: '$role' is not one of ${roles.joinToString(", ")}"
                } else if (role != null) problems += "$at.role: a $type has no role"
                val start = str("start") ?: "shown"
                if (start !in STARTS) problems += "$at.start: '$start' is not one of ${STARTS.joinToString(", ")}"
                val icon = str("icon"); val tone = str("tone"); val label = str("label")
                if (type == "action") {
                    if (icon == null || icon !in ICONS) problems += "$at.icon: required, one of ${ICONS.joinToString(", ")}"
                    if (tone == null || tone !in TONES) problems += "$at.tone: required, one of ${TONES.joinToString(", ")}"
                    if (label.isNullOrBlank()) problems += "$at.label: required (what a screen reader says)"
                    if (parent != "actions") problems += "$at: an action belongs in the row whose role is 'actions'"
                } else if (type == "button") {
                    if (label.isNullOrBlank()) problems += "$at.label: required (the button's first text)"
                    // A big button (the full-screen alarm's Stop and the wake alert's Dismiss and Pause) stands alone in the column.
                    val big = role?.startsWith("big-") == true
                    if (big && parent != null) problems += "$at: a ${role} button stands alone in the card, not inside a row"
                    if (!big && parent != "buttons") problems += "$at: a button belongs in the row whose role is 'buttons'"
                    if (icon != null || tone != null) problems += "$at: a button has a label and a role; icon and tone are for an action"
                } else if (type == "text") {
                    // A fixed text (the full-screen alarm's "TIMER EXPIRED"); every other text is written by the code.
                    if (icon != null || tone != null) problems += "$at: icon and tone are for an action"
                } else if (icon != null || tone != null || label != null) problems += "$at: icon, tone and label are for an action, a button or a fixed text"
                val fill = when (val f = element["fill"]) { null -> false; is Boolean -> f; else -> { problems += "$at.fill: must be true or false"; false } }
                val container = type in setOf("content", "row", "stack")
                val items = if (element.containsKey("items")) {
                    if (!container) { problems += "$at.items: a $type holds nothing"; emptyList() }
                    else parts(element["items"], "$at.items", if (type == "row") role else parent)
                } else emptyList()
                if (container && !element.containsKey("items")) problems += "$at: a $type needs items"
                out += CardNode(type, partId, role, start, fill, icon, tone, label, items)
            }
            return out
        }

        val top = parts(root["parts"], "parts", null)
        if (top.isEmpty()) problems += "parts: a card needs at least one part"
        return if (card == null || id == null) null else CardDef(card, id, top)
    }
}
