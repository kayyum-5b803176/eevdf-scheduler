package com.eevdf.capabilities.buslog

import com.eevdf.kernel.eventbus.BusRecord
import com.eevdf.kernel.eventbus.PacketInfo
import com.eevdf.kernel.eventbus.PacketResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TrafficFilterTest {

    private fun packet(id: Long, result: PacketResult = PacketResult.OK, local: Boolean = false, at: Long = 1_000_000, topic: String = "net:a.x") =
        BusRecord(
            id, topic, "s", "text", at,
            PacketInfo(id, "a/x", "x", "s", "a", "s/n.kt", local, result, 1, "{}", "true", emptyList(), null),
        )

    private fun bus(id: Long, payload: String = "true", topic: String = "t") = BusRecord(id, topic, "p", payload, 1_000_000)

    private val all = listOf(
        packet(1),
        packet(2, local = true),
        packet(3, PacketResult.NO_ANSWER),
        packet(4, PacketResult.FAILED, local = true),
        bus(5),
        bus(6, "← handled by 0 of 1\n  ✗ a/x  STOPPED", "net:group.g"),
    )

    private fun ids(records: List<BusRecord>) = records.map { it.id }

    @Test
    fun `by default a good packet inside one capability is hidden and everything else shows`() {
        assertEquals(listOf(1L, 3L, 4L, 5L, 6L), ids(TrafficFilter.visible(all, TrafficFilter.Choice())))
    }

    @Test
    fun `showing inside packets brings the routine ones back`() {
        assertEquals(listOf(1L, 2L, 3L, 4L, 5L, 6L), ids(TrafficFilter.visible(all, TrafficFilter.Choice(showInside = true))))
    }

    @Test
    fun `only problems keeps what did not go through, a local one included, and a group send with a stopped member`() {
        assertEquals(listOf(3L, 4L, 6L), ids(TrafficFilter.visible(all, TrafficFilter.Choice(problemsOnly = true))))
    }

    @Test
    fun `topics narrow the list and combine with the other choices`() {
        val rows = listOf(packet(1, topic = "net:a.x"), packet(2, PacketResult.BUSY, topic = "net:b.y"), bus(3, topic = "t"))
        assertEquals(listOf(2L), ids(TrafficFilter.visible(rows, TrafficFilter.Choice(topics = setOf("net:b.y")))))
        assertEquals(listOf(2L), ids(TrafficFilter.visible(rows, TrafficFilter.Choice(topics = setOf("net:b.y", "t"), problemsOnly = true))))
    }

    @Test
    fun `the summary counts the packets of the last five minutes`() {
        val now = 2_000_000L
        val rows = listOf(
            packet(1, at = now - 10_000),
            packet(2, PacketResult.FAILED, at = now - 60_000),
            packet(3, local = true, at = now - 120_000),
            packet(4, at = now - 301_000),
            bus(5),
        )
        val s = TrafficFilter.summary(rows, now)
        assertEquals(3, s.packets)
        assertEquals(1, s.problems)
        assertEquals(1, s.hiddenInside)
    }

    @Test
    fun `the summary text is empty with no packets and mentions what is hidden`() {
        assertEquals("", TrafficFilter.summaryText(TrafficFilter.Summary(0, 0, 0), false))
        assertEquals("1 packet · no problems", TrafficFilter.summaryText(TrafficFilter.Summary(1, 0, 0), false))
        assertEquals("128 packets · 2 with a problem · 90 inside one capability hidden", TrafficFilter.summaryText(TrafficFilter.Summary(128, 2, 90), false))
        assertEquals("128 packets · 2 with a problem", TrafficFilter.summaryText(TrafficFilter.Summary(128, 2, 90), true))
    }

    @Test
    fun `the sheet offers the two choices first and maps marks back to a choice`() {
        assertEquals(listOf(TrafficFilter.PROBLEMS_ONLY, TrafficFilter.SHOW_INSIDE, "a", "b"), TrafficFilter.options(listOf("a", "b")))
        val choice = TrafficFilter.choiceOf(setOf(TrafficFilter.PROBLEMS_ONLY, "a"))
        assertTrue(choice.problemsOnly)
        assertFalse(choice.showInside)
        assertEquals(setOf("a"), choice.topics)
        assertEquals(setOf(TrafficFilter.PROBLEMS_ONLY, "a"), TrafficFilter.marked(choice))
    }

    @Test
    fun `the toolbar count is the narrowed topics plus Only problems, and showing inside packets does not count`() {
        val known = setOf("a", "b", "c")
        assertEquals(0, TrafficFilter.badge(TrafficFilter.Choice(), known))
        assertEquals(0, TrafficFilter.badge(TrafficFilter.Choice(showInside = true), known))
        assertEquals(1, TrafficFilter.badge(TrafficFilter.Choice(problemsOnly = true), known))
        assertEquals(2, TrafficFilter.badge(TrafficFilter.Choice(topics = setOf("a", "b")), known))
        assertEquals(0, TrafficFilter.badge(TrafficFilter.Choice(topics = known), known))
        assertEquals(3, TrafficFilter.badge(TrafficFilter.Choice(topics = setOf("a", "b"), problemsOnly = true), known))
    }

    private val group = BusRecord(7, "net:task.changed", "s", "text", 1_000_000, multicast = com.eevdf.kernel.eventbus.MulticastInfo(7, "task.changed", "task", "s", "s/n.kt", "{}", 2, null, emptyList()))

    private fun socket(id: Long, result: PacketResult = PacketResult.OK, topic: String = "net:link.hardlink.check") =
        BusRecord(id, topic, "s", "text", 1_000_000, PacketInfo(0, "a.x", "x", "s", "a", "s/n.kt", false, result, 0, "{}", "true", emptyList(), null, socketCount = 12))

    @Test
    fun `every row has one kind, in the words of a network`() {
        assertEquals(listOf(TrafficFilter.Kind.UNICAST, TrafficFilter.Kind.EVENT, TrafficFilter.Kind.MULTICAST, TrafficFilter.Kind.SOCKET), listOf(packet(1), bus(5), group, socket(8)).map { TrafficFilter.kindOf(it) })
    }

    @Test
    fun `a socket that works is not in the list, one with a problem or that is watched is`() {
        val rows = listOf(packet(1), socket(8), socket(9, PacketResult.FAILED), socket(10, topic = "net:a.seen"))
        assertEquals(listOf(1L, 9L), ids(TrafficFilter.visible(rows, TrafficFilter.Choice())))
        assertEquals(listOf(1L, 9L, 10L), ids(TrafficFilter.visible(rows, TrafficFilter.Choice(watched = setOf("net:a.seen")))))
        val summary = TrafficFilter.summary(rows, 1_000_000)
        assertEquals(1 to 1, summary.packets to summary.problems)   // a socket is no packet, its problem counts
    }

    @Test
    fun `the kinds narrow the list and nothing chosen shows all`() {
        val rows = all + group + socket(9, PacketResult.FAILED)
        fun only(vararg kinds: TrafficFilter.Kind) = ids(TrafficFilter.visible(rows, TrafficFilter.Choice(kinds = kinds.toSet())))
        assertEquals(listOf(5L, 6L), only(TrafficFilter.Kind.EVENT))
        assertEquals(listOf(1L, 3L, 4L), only(TrafficFilter.Kind.UNICAST))
        assertEquals(listOf(7L), only(TrafficFilter.Kind.MULTICAST))
        assertEquals(listOf(9L), only(TrafficFilter.Kind.SOCKET))
        assertEquals(only(), only(*TrafficFilter.Kind.values()))
    }

    @Test
    fun `the kind sheet marks and unmarks, and all marked is stored as none`() {
        assertEquals(listOf("v1 · Events", "v2 · Unicast", "v2 · Multicast", "v2 · Sockets"), TrafficFilter.kindOptions)
        assertEquals(setOf("v2 · Sockets"), TrafficFilter.kindsMarked(setOf(TrafficFilter.Kind.SOCKET)))
        assertEquals(setOf(TrafficFilter.Kind.UNICAST), TrafficFilter.kindsOf(setOf("v2 · Unicast")))
        assertEquals(emptySet<TrafficFilter.Kind>(), TrafficFilter.kindsOf(TrafficFilter.kindOptions.toSet()))
        assertEquals(listOf(0, 1, 0), listOf(emptySet(), setOf(TrafficFilter.Kind.EVENT), TrafficFilter.Kind.values().toSet()).map { TrafficFilter.kindBadge(it) })
    }

    @Test
    fun `an empty list of sockets says that they are fine`() {
        assertEquals("No events yet", TrafficFilter.emptyText(false, emptySet()))
        assertEquals("Nothing matches the filter", TrafficFilter.emptyText(true, setOf(TrafficFilter.Kind.EVENT)))
        assertTrue(TrafficFilter.emptyText(true, setOf(TrafficFilter.Kind.SOCKET)).startsWith("No socket has a problem"))
    }
}
