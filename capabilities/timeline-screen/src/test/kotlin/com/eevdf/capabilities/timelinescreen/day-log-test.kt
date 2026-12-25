package com.eevdf.capabilities.timelinescreen

import com.eevdf.capabilities.taskstorage.Timeline
import org.junit.Assert.assertEquals
import org.junit.Test

class DayLogTest {
    private val h = 3_600_000L
    private val day = 24 * h
    private fun time(at: Long) = "%02d:%02d".format(at / h % 24, at / 60_000 % 60)
    private fun part(task: String, start: Double, end: Double, place: String = "p", device: String = "Phone", profile: Long = 0, running: Boolean = false, endedOn: String? = null) =
        Timeline.Part(task, task, (start * h).toLong(), (end * h).toLong(), running, place, device, profile, endedOn)
    private fun log(vararg p: Timeline.Part, now: Double = 24.0, first: Double? = 0.0) =
        DayLog(Timeline.Answer(p.toList(), first?.let { (it * h).toLong() }), 0, day, (now * h).toLong(), ::time)

    @Test fun `runs, devices and gaps in order`() {
        val l = log(part("Report", 9.0, 11.5, endedOn = "Tablet"), part("Read", 11.5, 12.5, "t", "Tablet", 10), part("Maths", 14.0, 15.0, running = true), now = 15.0, first = 9.0)
        assertEquals(listOf(
            "09:00 – 11:30  Report | Phone · main profile · 2 h 30 min · ended on Tablet",
            "11:30 – 12:30  Read | Tablet · profile 10 · 1 h",
            "12:30 – 14:00  Nothing recorded | 1 h 30 min",
            "14:00 – now  Maths | Phone · main profile · 1 h",
        ), l.lines.map { "${it.title} | ${it.detail}" })
        assertEquals(listOf("Phone · main profile", "Tablet · profile 10"), l.rows.map { it.label })
        assertEquals(listOf(0, 3), l.rows[0].bars.map { it.line })
        assertEquals(9 * h to 15 * h, l.axisStart to l.axisEnd)
    }

    @Test fun `a run over midnight is cut at the day, and a renewed slice is one line`() {
        val l = log(part("a", -1.0, 1.0), part("a", 1.0, 2.0), part("b", 23.0, 25.0))
        assertEquals(listOf("00:00 – 02:00  a", "02:00 – 23:00  Nothing recorded", "23:00 – 00:00  b"), l.lines.map { it.title })
        assertEquals(0L to day, l.axisStart to l.axisEnd)
    }

    @Test fun `two equal phones stay two rows, and an empty day is empty`() {
        assertEquals(2, log(part("a", 1.0, 2.0, "x"), part("b", 2.0, 3.0, "y")).rows.map { it.label }.toSet().size)
        assertEquals(0, log(first = null).lines.size)
    }

    @Test fun `the chart always shows some hours, also at either end of the day`() {
        for (start in listOf(0.0, 12.2, 23.9)) log(part("a", start, start + 0.05)).let {
            assertEquals(4 * h, it.axisEnd - it.axisStart)
            assert(it.axisStart >= 0 && it.axisEnd <= day)
        }
    }
}
