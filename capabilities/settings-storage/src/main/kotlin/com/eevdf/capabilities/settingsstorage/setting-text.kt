package com.eevdf.capabilities.settingsstorage

/**
 * A setting's value as a text with its type, the same on every device; "" is "not set" (7.77.0; moved here from the sync in 7.77.1).
 * These texts are kept in the `setting` table, so the way they are written must never change.
 */
internal object SettingText {
    fun write(value: Any): String = when (value) {
        is Boolean -> "b:$value"
        is Int -> "i:$value"
        is Long -> "l:$value"
        is Float -> "f:$value"
        is Set<*> -> value.map { it.toString() }.sorted().joinToString(",", "ss:[", "]") { quote(it) }
        else -> "s:$value"
    }

    fun read(text: String): Any? {
        val value = text.substringAfter(':', "")
        return when (text.substringBefore(':')) {
            "b" -> value == "true"
            "i" -> value.toIntOrNull()
            "l" -> value.toLongOrNull()
            "f" -> value.toFloatOrNull()
            "s" -> value
            "ss" -> STRING.findAll(value).map { unquote(it.groupValues[1]) }.toSet()
            else -> null
        }
    }

    /** One JSON string. */
    private val STRING = Regex("\"((?:[^\"\\\\]|\\\\.)*)\"")
    private val ESCAPE = Regex("\\\\(?:u([0-9a-fA-F]{4})|(.))")

    private fun quote(s: String) = buildString {
        append('"')
        for (c in s) when {
            c == '"' || c == '\\' -> append('\\').append(c)
            c == '\n' -> append("\\n")
            c == '\r' -> append("\\r")
            c == '\t' -> append("\\t")
            c < ' ' || c == '\u2028' || c == '\u2029' -> append("\\u").append(c.code.toString(16).padStart(4, '0'))
            else -> append(c)
        }
        append('"')
    }

    private fun unquote(s: String) = ESCAPE.replace(s) { m ->
        if (m.groupValues[1].isNotEmpty()) m.groupValues[1].toInt(16).toChar().toString() else when (val c = m.groupValues[2]) {
            "n" -> "\n"
            "r" -> "\r"
            "t" -> "\t"
            else -> c
        }
    }
}
