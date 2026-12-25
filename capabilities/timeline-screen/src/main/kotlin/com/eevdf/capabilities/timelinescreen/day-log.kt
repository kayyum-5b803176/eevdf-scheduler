package com.eevdf.capabilities.timelinescreen

import com.eevdf.capabilities.taskstorage.Timeline

/** Turns the runs of one day into the chart's rows and the log's lines (7.72.0). Pure: times come in, texts are made by [time]. */
internal class DayLog(answer: Timeline.Answer, from: Long, to: Long, now: Long, time: (Long) -> String) {

    /** One line of the log. */
    class Line(val start: Long, val end: Long, val title: String, val detail: String)

    /** One bar; [line] is its place in [lines]. */
    class Bar(val start: Long, val end: Long, val line: Int)

    /** One device + profile. */
    class Row(val label: String, val bars: List<Bar>)

    val lines: List<Line>
    val rows: List<Row>

    /** The hours the chart shows: whole hours around what happened, at least [MIN_HOURS]. */
    val axisStart: Long
    val axisEnd: Long
    val ticks: List<Long>

    init {
        val parts = join(answer.parts.sortedBy { it.start }.map { it.copy(start = maxOf(it.start, from), end = minOf(it.end, to)) })
            .filter { it.running || it.end - it.start >= SECOND }
        val labels = labels(parts)
        val lines = ArrayList<Line>()
        val bars = LinkedHashMap<String, ArrayList<Bar>>()
        var covered = answer.firstPressAt?.let { maxOf(it, from) } ?: to
        fun gap(until: Long) {
            if (until - covered >= SHORTEST_GAP) lines += Line(covered, until, "${time(covered)} – ${time(until)}  Nothing recorded", length(until - covered))
        }
        for (part in parts) {
            gap(part.start)
            covered = maxOf(covered, part.end)
            bars.getOrPut(part.place) { ArrayList() } += Bar(part.start, part.end, lines.size)
            val detail = listOfNotNull(labels.getValue(part.place), length(part.end - part.start), part.endedOn?.let { "ended on $it" })
            lines += Line(part.start, part.end, "${time(part.start)} – ${if (part.running) "now" else time(part.end)}  ${part.task}", detail.joinToString(" · "))
        }
        gap(minOf(to, now))
        this.lines = lines
        rows = bars.map { (place, list) -> Row(labels.getValue(place), list) }.sortedBy { it.label }

        val first = parts.minOfOrNull { it.start } ?: from
        val last = parts.maxOfOrNull { it.end } ?: from
        var low = (first - from) / HOUR
        var high = ((last - from) + HOUR - 1) / HOUR
        val day = ((to - from) + HOUR - 1) / HOUR
        while (high - low < MIN_HOURS) { if (high < day) high++; if (high - low < MIN_HOURS && low > 0) low--; if (low == 0L && high >= day) break }
        axisStart = from + low * HOUR
        axisEnd = from + high * HOUR
        val step = when { high - low <= 6 -> 1L; high - low <= 12 -> 2L; else -> 4L }
        ticks = (low..high step step).map { from + it * HOUR }
    }

    /** A task whose slice was renewed at once on the same device is one line, not many. */
    private fun join(parts: List<Timeline.Part>): List<Timeline.Part> {
        val out = ArrayList<Timeline.Part>()
        for (part in parts) {
            val last = out.lastOrNull()
            if (last != null && last.taskId == part.taskId && last.place == part.place && part.start - last.end in 0..SECOND)
                out[out.size - 1] = last.copy(end = part.end, running = part.running, endedOn = part.endedOn)
            else out += part
        }
        return out
    }

    /** "Pixel 7 · main profile". Two places with the same name (two equal phones) get a number, so they never look like one. */
    private fun labels(parts: List<Timeline.Part>): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        for (part in parts.distinctBy { it.place }.sortedBy { it.place }) {
            val name = "${part.device} · ${if (part.profile == 0L) "main profile" else "profile ${part.profile}"}"
            val same = out.values.count { it == name || it.startsWith("$name (") }
            out[part.place] = if (same == 0) name else "$name (${same + 1})"
        }
        return out
    }

    companion object {
        private const val SECOND = 1_000L
        private const val HOUR = 3_600_000L
        private const val MIN_HOURS = 4
        const val SHORTEST_GAP = 60_000L

        fun length(ms: Long): String {
            val s = ms / SECOND
            return when {
                s < 60 -> "$s s"
                s < 3600 -> "${s / 60} min"
                s % 3600 < 60 -> "${s / 3600} h"
                else -> "${s / 3600} h ${s % 3600 / 60} min"
            }
        }
    }
}
