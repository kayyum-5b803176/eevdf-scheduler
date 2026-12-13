package com.eevdf.capabilities.addtaskscreen

/**
 * Reading and checking what a person types on the task screen. Plain Kotlin, no Android: every rule is here once, so the
 * sheets (which check as you type) and Save (which checks everything again) can never disagree, and the rules are unit-tested.
 *
 * A problem is a short message ready to show under a field; null means the text is fine.
 */

/** "30m", "2h", "1d4h", "90" (seconds) → seconds, clamped to 1s..365d; 0 when there is nothing readable. */
internal fun parseQuotaInput(raw: String): Long {
    val s = raw.trim().lowercase()
    if (s.isEmpty()) return 0L
    val d   = Regex("""(\d+)\s*d""").find(s)?.groupValues?.get(1)?.toLongOrNull() ?: 0L
    val h   = Regex("""(\d+)\s*h""").find(s)?.groupValues?.get(1)?.toLongOrNull() ?: 0L
    val m   = Regex("""(\d+)\s*m(?!o)""").find(s)?.groupValues?.get(1)?.toLongOrNull() ?: 0L
    val sec = Regex("""(\d+)\s*s""").find(s)?.groupValues?.get(1)?.toLongOrNull() ?: 0L
    val total = d * 86_400L + h * 3_600L + m * 60L + sec
    // A bare number with no unit letter is read as seconds.
    val bare = if (d == 0L && h == 0L && m == 0L && sec == 0L) s.toLongOrNull() else null
    val result = bare ?: total
    if (result <= 0L) return 0L
    return result.coerceIn(1L, 365L * 86_400L)
}

/** Seconds → "1d 4h 30m 10s" ("0s" for nothing). */
internal fun formatQuotaDuration(totalSec: Long): String {
    if (totalSec <= 0L) return "0s"
    var rem = totalSec
    val d = rem / 86_400L; rem %= 86_400L
    val h = rem /  3_600L; rem %=  3_600L
    val m = rem /     60L
    val s = rem %     60L
    val parts = buildList {
        if (d > 0) add("${d}d")
        if (h > 0) add("${h}h")
        if (m > 0) add("${m}m")
        if (s > 0) add("${s}s")
    }
    return parts.joinToString(" ").ifEmpty { "0s" }
}

/** "01-30" (mm-ss) or a bare number of seconds → seconds, clamped to 0..300. Empty or unreadable is 0. */
internal fun parseDelayInput(raw: String): Long {
    val trimmed = raw.trim()
    return if (trimmed.contains('-')) {
        val parts = trimmed.split('-')
        val mm = parts.getOrNull(0)?.toLongOrNull() ?: 0L
        val ss = parts.getOrNull(1)?.toLongOrNull() ?: 0L
        (mm * 60 + ss).coerceIn(0, 300)
    } else {
        trimmed.toLongOrNull()?.coerceIn(0, 300) ?: 0L
    }
}

/** Seconds → "0s (no delay)", "45s", "2 min", "1m 30s". */
internal fun formatDelaySecs(secs: Long): String = when {
    secs == 0L      -> "0s (no delay)"
    secs < 60       -> "${secs}s"
    secs % 60 == 0L -> "${secs / 60} min"
    else            -> "${secs / 60}m ${secs % 60}s"
}

internal object TaskChecks {
    private const val FORMAT = "Use NdNhNmNs, e.g. 30m, 2h, 1d4h (1s–365d)"

    /** A duration. Empty is fine when [required] is false. */
    fun duration(text: String, required: Boolean): String? {
        if (text.isBlank()) return if (required) "Required. $FORMAT" else null
        return if (parseQuotaInput(text) <= 0L) FORMAT else null
    }

    /** A countdown: empty, "mm-ss" or seconds, at most 5 minutes. */
    fun delay(text: String): String? {
        val t = text.trim()
        if (t.isEmpty()) return null
        if (!Regex("""\d{1,2}-\d{1,2}|\d{1,3}""").matches(t)) return "Use mm-ss, e.g. 01-30"
        val raw = if (t.contains('-')) t.split('-').let { (it[0].toLong()) * 60 + it[1].toLong() } else t.toLong()
        return if (raw > 300) "At most 5 minutes (05-00)" else null
    }

    /** Quota and period together: both empty is "no quota"; otherwise both must be durations and quota may not exceed period. */
    fun quota(quota: String, period: String): String? {
        if (quota.isBlank()) return null
        val q = parseQuotaInput(quota)
        if (q <= 0L) return "Quota must be at least 1 second (e.g. 30m, 2h, 1d)"
        val p = parseQuotaInput(period)
        if (p <= 0L) return "Period must be at least 1 second (e.g. 1d, 7d)"
        if (q > p) return "Quota (${formatQuotaDuration(q)}) cannot exceed period (${formatQuotaDuration(p)})"
        return null
    }

    /** Pinned share: empty is "auto". [otherPinned] is what the siblings already pin. Returns the problem. */
    fun share(text: String, otherPinned: Double): String? {
        val t = text.trim()
        if (t.isEmpty()) return null
        val v = t.toDoubleOrNull() ?: return "A number like 12.5"
        if (v < 0.01 || v > 99.99) return "Value must be between 0.01 and 99.99."
        val total = otherPinned + v
        if (total > 100.0) {
            return "Total pinned share would be ${"%.2f".format(total)}% (siblings: ${"%.2f".format(otherPinned)}%). " +
                "Reduce this or sibling pinned tasks so total ≤ 100%."
        }
        return null
    }

    /** Pinned share: a warning that is not an error (everything pinned). */
    fun shareWarning(text: String, otherPinned: Double): String? {
        val v = text.trim().toDoubleOrNull() ?: return null
        return if (v in 0.01..99.99 && otherPinned + v >= 99.99 && otherPinned + v <= 100.0)
            "Warning: all 100% is pinned. Floating tasks will receive 0% share." else null
    }

    /** A whole number from [min] to [max]. */
    fun whole(text: String, min: Int, max: Int): String? {
        val n = text.trim().toIntOrNull()
        return if (n == null || n !in min..max) "Enter a whole number from $min to $max" else null
    }

    /** SCHED_DEADLINE: runtime and deadline are required, runtime may not exceed the deadline. Period is optional. */
    fun deadline(runtime: String, deadline: String, period: String): String? {
        val r = parseQuotaInput(runtime)
        val d = parseQuotaInput(deadline)
        if (r <= 0L) return "Runtime must be at least 1s for SCHED_DEADLINE (e.g. 10m)"
        if (d <= 0L) return "Deadline must be at least 1s for SCHED_DEADLINE (e.g. 30m)"
        if (r > d) return "Runtime (${formatQuotaDuration(r)}) cannot exceed deadline (${formatQuotaDuration(d)})"
        if (period.isNotBlank() && parseQuotaInput(period) <= 0L) return "Period: $FORMAT"
        return null
    }

    /** Real-time: at least one active day. */
    fun realtime(dayCount: Int): String? = if (dayCount == 0) "Select at least one active day" else null

    /** The activation time of a real-time task: HH:MM:SS (the end may be left out). Empty is midnight. */
    fun activation(text: String): String? =
        if (parseActivation(text) == null) "Use HH:MM:SS, e.g. 07:30:00" else null
}

/** "HH:MM:SS", "HH:MM" or "HH" → (hour, minute, second); empty is 0:0:0; null when it cannot be read or is out of range. */
internal fun parseActivation(text: String): Triple<Int, Int, Int>? {
    val t = text.trim()
    if (t.isEmpty()) return Triple(0, 0, 0)
    val parts = t.split(':').map { it.trim().toIntOrNull() ?: return null }
    if (parts.size > 3) return null
    val h = parts.getOrElse(0) { 0 }
    val m = parts.getOrElse(1) { 0 }
    val s = parts.getOrElse(2) { 0 }
    return if (h in 0..23 && m in 0..59 && s in 0..59) Triple(h, m, s) else null
}

internal fun formatActivation(h: Int, m: Int, s: Int): String = "%02d:%02d:%02d".format(h, m, s)
