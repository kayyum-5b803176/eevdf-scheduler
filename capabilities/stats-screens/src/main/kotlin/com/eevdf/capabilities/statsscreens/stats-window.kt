package com.eevdf.capabilities.statsscreens

private const val MINUTE = 60L
private const val HOUR = 3_600L
private const val DAY = 86_400L
private const val YEAR = 365L * DAY

/**
 * The seconds in an analysis window as the person types it: "7d", "24h", "1d 12h", "30m". A number alone is seconds, as before.
 * Null when there is no time in [raw]; the longest is a year. Used by the Overview and the Charts tab.
 */
internal fun parseStatsWindow(raw: String): Long? {
    val text = raw.trim().lowercase()
    fun amount(unit: String): Long = Regex("""(?<!\d)(\d{1,9})\s*$unit""").find(text)?.groupValues?.get(1)?.toLong() ?: 0L
    val total = amount("d") * DAY + amount("h") * HOUR + amount("m(?!o)") * MINUTE + amount("s")
    val seconds = if (total > 0L) total else text.toLongOrNull() ?: 0L
    return if (seconds > 0L) seconds.coerceAtMost(YEAR) else null
}
