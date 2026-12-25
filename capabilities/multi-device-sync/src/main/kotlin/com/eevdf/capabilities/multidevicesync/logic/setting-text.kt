package com.eevdf.capabilities.multidevicesync.logic

/** A setting's value as a text with its type, the same on every device; "" is "not set". */
internal object SettingText {
    fun write(value: Any): String = when (value) {
        is Boolean -> "b:$value"
        is Int -> "i:$value"
        is Long -> "l:$value"
        is Float -> "f:$value"
        is Set<*> -> "ss:" + MiniJson.write(value.map { it.toString() }.sorted())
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
            "ss" -> (MiniJson.parse(value) as? List<*>)?.map { it.toString() }?.toSet()
            else -> null
        }
    }
}
