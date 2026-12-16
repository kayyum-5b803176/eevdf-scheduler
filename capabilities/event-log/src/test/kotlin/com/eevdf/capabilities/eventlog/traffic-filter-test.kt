package com.eevdf.capabilities.eventlog

import com.eevdf.kernel.eventbus.BusEventRecord
import com.eevdf.kernel.eventbus.PacketInfo
import com.eevdf.kernel.eventbus.PacketResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TrafficFilterTest {

    private fun packet(id: Long, result: PacketResult = PacketResult.OK, local: Boolean = false, at: Long = 1_000_000, topic: String = "net:a/x") =
        BusEventRecord(
            id, topic, "s", "text", at,
            PacketInfo(id, "a/x", "x", "s", "a", "s/n.kt", local, result, 1, "{}", "true", emptyList(), null),
        )

    private fun bus(id: Long, payload: String = "true", topic: String = "t") = BusEventRecord(id, topic, "p", payload, 1_000_000)

    private val all = listOf(
        packet(1),
        packet(2, local = true),
        packet(3, PacketResult.NO_ANSWER),
        packet(4, PacketResult.FAILED, local = true),
        bus(5),
        bus(6, "← handled by 0 of 1\n  ✗ a/x  STOPPED", "net:group/g"),
    )

    private fun ids(records: List<BusEventRecord>) = records.map { it.id }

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
        val rows = listOf(packet(1, topic = "net:a/x"), packet(2, PacketResult.BUSY, topic = "net:b/y"), bus(3, topic = "t"))
        assertEquals(listOf(2L), ids(TrafficFilter.visible(rows, TrafficFilter.Choice(topics = setOf("net:b/y")))))
        assertEquals(listOf(2L), ids(TrafficFilter.visible(rows, TrafficFilter.Choice(topics = setOf("net:b/y", "t"), problemsOnly = true))))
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

    @Test
    fun `a row with a packet is bus v2 and any other row is a bus v1 event`() {
        assertEquals(TrafficFilter.Version.V2, TrafficFilter.versionOf(packet(1)))
        assertEquals(TrafficFilter.Version.V1, TrafficFilter.versionOf(bus(5)))
    }

    @Test
    fun `the version choice narrows to one bus and nothing chosen shows both`() {
        assertEquals(listOf(5L, 6L), ids(TrafficFilter.visible(all, TrafficFilter.Choice(versions = setOf(TrafficFilter.Version.V1)))))
        assertEquals(listOf(1L, 3L, 4L), ids(TrafficFilter.visible(all, TrafficFilter.Choice(versions = setOf(TrafficFilter.Version.V2)))))
        assertEquals(ids(TrafficFilter.visible(all, TrafficFilter.Choice())), ids(TrafficFilter.visible(all, TrafficFilter.Choice(versions = TrafficFilter.Version.values().toSet()))))
    }

    @Test
    fun `the version sheet marks and unmarks, and both marked is stored as none`() {
        assertEquals(listOf("v1 · Events", "v2 · Packets"), TrafficFilter.versionOptions)
        assertEquals(setOf("v2 · Packets"), TrafficFilter.versionsMarked(setOf(TrafficFilter.Version.V2)))
        assertEquals(setOf(TrafficFilter.Version.V2), TrafficFilter.versionsOf(setOf("v2 · Packets")))
        assertEquals(emptySet<TrafficFilter.Version>(), TrafficFilter.versionsOf(TrafficFilter.versionOptions.toSet()))
        assertEquals(emptySet<TrafficFilter.Version>(), TrafficFilter.versionsOf(emptySet()))
    }

    @Test
    fun `the version badge counts one narrowed version and is zero for none or both`() {
        assertEquals(0, TrafficFilter.versionBadge(emptySet()))
        assertEquals(1, TrafficFilter.versionBadge(setOf(TrafficFilter.Version.V1)))
        assertEquals(0, TrafficFilter.versionBadge(TrafficFilter.Version.values().toSet()))
    }
}
