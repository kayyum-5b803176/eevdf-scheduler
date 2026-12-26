package com.eevdf.capabilities.buslog

import com.eevdf.capabilities.buslog.TrafficSort.By
import com.eevdf.capabilities.buslog.TrafficSort.Choice
import com.eevdf.capabilities.buslog.TrafficSort.Order
import com.eevdf.kernel.eventbus.BusRecord
import com.eevdf.kernel.eventbus.MulticastInfo
import com.eevdf.kernel.eventbus.PacketInfo
import com.eevdf.kernel.eventbus.PacketResult
import org.junit.Assert.assertEquals
import org.junit.Test

class TrafficSortTest {
    private fun packet(id: Long, ms: Long, bytes: Int, request: String = "{a=1}") = BusRecord(
        id, "net:b/x.read", "a", "", id, PacketInfo(id, "b/x.read", "x.read", "a", "b", "a/f.kt", false, PacketResult.OK, ms, request, "", emptyList(), null, encodedBytes = bytes),
    )
    private val event = BusRecord(5, "sync.failed", "a", "x", 5)
    private val multicast = BusRecord(6, "net:multicast/t/changed", "a", "", 6, multicast = MulticastInfo(6, "multicast/t/changed", "changed", "a", "a/f.kt", "{}", 7, null, emptyList(), encodedBytes = 50))

    /** Newest first, as the log gives them: a multicast, a v1 event, a typed packet, an empty one and two with fields. */
    private val log = listOf(multicast, event, packet(4, 9, 0, "Thing(a)"), packet(3, 2, 0, "Unit"), packet(2, 30, 40), packet(1, 2, 90))

    private fun ids(by: By, order: Order) = TrafficSort.sorted(log, Choice(by, order)).map { it.id }

    @Test
    fun `the default is the log as it was`() = assertEquals(log, TrafficSort.sorted(log, Choice()))

    @Test
    fun `time, size and process sort both ways and rows without the value stay last`() {
        assertEquals(listOf(1L, 2, 3, 4, 5, 6), ids(By.TIME, Order.ASCENDING))
        assertEquals(listOf(1L, 6, 2, 3, 5, 4), ids(By.SIZE, Order.DESCENDING))
        assertEquals(listOf(3L, 2, 6, 1, 5, 4), ids(By.SIZE, Order.ASCENDING))
        assertEquals(listOf(2L, 4, 6, 3, 1, 5), ids(By.PROCESS, Order.DESCENDING))
        assertEquals(listOf(3L, 1, 6, 4, 2, 5), ids(By.PROCESS, Order.ASCENDING))
    }

    @Test
    fun `the row says its size only while sorting by size`() {
        assertEquals("90 bytes · Ok", TrafficSort.metric(log.last(), Choice(By.SIZE), "Ok"))
        assertEquals("no size · by a", TrafficSort.metric(event, Choice(By.SIZE), "by a"))
        assertEquals("Ok", TrafficSort.metric(log.last(), Choice(By.PROCESS), "Ok"))
    }

    @Test
    fun `the sheet's words lead back to the choice`() {
        for (b in By.values()) for (o in Order.values()) assertEquals(Choice(b, o), TrafficSort.choiceOf(b.option, o.option))
    }
}
