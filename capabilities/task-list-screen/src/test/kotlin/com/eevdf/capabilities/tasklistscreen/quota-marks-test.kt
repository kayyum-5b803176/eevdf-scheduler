package com.eevdf.capabilities.tasklistscreen

import com.eevdf.capabilities.taskstorage.Task
import com.eevdf.capabilities.taskstorage.TaskDisplayItem
import org.junit.Assert.assertEquals
import org.junit.Test

/** Every list shows quota in the same way, whatever made its rows. */
class QuotaMarksTest {

    private val marks = mapOf("over" to QuotaMark.OVER, "nearly" to QuotaMark.NEARLY)
    private fun row(name: String, depth: Int, arrow: Boolean = false, done: Boolean = false) =
        TaskDisplayItem(Task(id = name, name = name, priority = 4, timeSliceSeconds = 60L, isCompleted = done), depth, symlinkId = if (arrow) "s" else null)

    private fun marked(vararg rows: TaskDisplayItem, above: QuotaMark = QuotaMark.NONE): String =
        marked(rows.toList(), own = { marks[it] ?: QuotaMark.NONE }) { top -> top.map { above } }
            .joinToString("") { if (it.effectiveQuotaExceeded) "X" else if (it.effectiveQuotaWarning) "w" else "-" }

    @Test fun `a row takes over what the groups above it have, and the next group begins anew`() =
        assertEquals("-XXX--w", marked(row("g", 0), row("over", 1), row("a", 2), row("b", 3), row("c", 1), row("h", 0), row("nearly", 1)))

    @Test fun `over is stronger than nearly, in both directions`() =
        assertEquals("wXwXX", marked(row("nearly", 0), row("over", 1), row("a", 1), row("over", 0), row("nearly", 1)))

    @Test fun `at the top of a drill level the groups above are not on screen, and count`() =
        assertEquals("XX", marked(row("a", 0), row("nearly", 0), above = QuotaMark.OVER))

    @Test fun `an arrow and a finished task stay as they are`() =
        assertEquals("X--X", marked(row("over", 0), row("a", 1, arrow = true), row("over", 1, done = true), row("b", 1)))

    @Test fun `no rows, no question`() = assertEquals("", marked())
}
