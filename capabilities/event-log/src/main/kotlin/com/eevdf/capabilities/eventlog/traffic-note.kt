package com.eevdf.capabilities.eventlog

/**
 * The orange line on a Traffic row for a packet that did not get through (7.34.0). The network writes each packet's hops into the
 * log text, one per line (see `Trace.render`); this reads the hop that is marked LOST, STOPPED or FAILED. Pure: text in, text out.
 */
object TrafficNote {
    private val marked = Regex("^\\s+[✗●]\\s+(\\S+)\\s+(LOST|STOPPED|FAILED)\\s*$", RegexOption.MULTILINE)

    /** The note for [payload], or an empty string when every hop passed (or the row is not a network packet). */
    fun of(payload: String): String {
        val hit = marked.find(payload) ?: return ""
        val hop = hit.groupValues[1]
        return when (hit.groupValues[2]) {
            "LOST" -> "Lost at $hop: entered, never answered"
            "STOPPED" -> "Stopped at $hop"
            else -> "Failed at $hop"
        }
    }
}
