package com.eevdf.capabilities.buslog

import com.eevdf.capabilities.buslog.NetworkMap.Level
import com.eevdf.capabilities.buslog.PacketSheet.Part
import com.eevdf.kernel.network.LineStats
import com.eevdf.kernel.network.SeenQuestion
import com.eevdf.kernel.network.SocketState
import com.eevdf.kernel.network.SocketStats
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SocketsViewTest {

    private fun line(from: String = "task-list-screen", file: String = "task-adapter.kt", asked: Long = 12_480, failed: Long = 0, seen: List<SeenQuestion> = emptyList()) =
        LineStats(from, file, asked, failed, 20.4, "Study: 600 s", "480 s left", if (failed > 0) "divided by zero (quota-rule.kt:12)" else "", seen)

    private fun socket(state: SocketState = SocketState.READY, vararg lines: LineStats, name: String = "quota.read", watched: Boolean = false) =
        SocketStats("task-scheduling.$name", "task-scheduling", "quota", state, watched, lines.toList())

    @Test
    fun `one row for each capability that asks, its files together`() {
        val rows = SocketsView.rows(listOf(socket(SocketState.READY, line(), line(file = "status-bar.kt", asked = 20), line("stats-screens", "card.kt", 3))))
        assertEquals(listOf("stats-screens → task-scheduling", "task-list-screen → task-scheduling"), rows.map { it.route })
        assertEquals("12,500 asked · 0 failed · slowest 0.02 ms", rows[1].metric)
        assertEquals(listOf("open", "", Level.OK), listOf(rows[1].state, rows[1].note, rows[1].level))
    }

    @Test
    fun `one inside a capability, and one that nobody asks yet`() {
        assertEquals("inside task-scheduling", SocketsView.rows(listOf(socket(SocketState.READY, line("task-scheduling")))).single().route)
        assertEquals("nobody → task-scheduling", SocketsView.rows(listOf(socket())).single().route)
    }

    @Test
    fun `those with a problem come first and say why`() {
        val rows = SocketsView.rows(listOf(
            socket(SocketState.READY, line(), name = "a.read"), socket(SocketState.READY, line(failed = 2), name = "b.read"),
            socket(SocketState.CLOSED, line(failed = 5), name = "c.read"), socket(SocketState.MISSING, line(failed = 1), name = "d.read"),
        ))
        assertEquals(listOf("closed", "missing", "open", "open"), rows.map { it.state })
        assertEquals("divided by zero (quota-rule.kt:12) · tries again every 30 s", rows[0].note)
        assertEquals("Nothing answers: the box was not started", rows[1].note)
        assertEquals("Last problem: divided by zero (quota-rule.kt:12)", rows[2].note)
        assertEquals("3 sockets have a problem: see Sockets", SocketsView.warning(rows))
        assertEquals("", SocketsView.warning(rows.takeLast(1)))
    }

    @Test
    fun `a box that nothing answers is no box of the Map`() {
        assertEquals(mapOf("task-scheduling" to setOf("quota")), SocketsView.boxes(listOf(socket(), socket(name = "b.read"))))
        assertEquals(emptyMap<String, Set<String>>(), SocketsView.boxes(listOf(socket(SocketState.MISSING))))
    }

    @Test
    fun `a watched socket shows its questions, the newest first`() {
        val parts = SocketsView.sheet(socket(SocketState.READY, line(seen = listOf(SeenQuestion(1, "first", "a"), SeenQuestion(2, "second", "b"))), watched = true)) { "$it" }
        assertEquals(listOf("2  second", "1  first"), parts.filterIsInstance<Part.Line>().map { it.label }.takeLast(2))
        assertTrue(parts.filterIsInstance<Part.Note>().any { it.text == "● open, watched" })
    }
}
