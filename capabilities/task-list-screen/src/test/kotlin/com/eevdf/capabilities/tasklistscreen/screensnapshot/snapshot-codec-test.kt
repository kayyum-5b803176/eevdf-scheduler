package com.eevdf.capabilities.tasklistscreen.screensnapshot

import com.eevdf.capabilities.tasklistscreen.screensnapshot.SnapshotTab.QUEUE
import com.eevdf.capabilities.tasklistscreen.screensnapshot.SnapshotTab.SCHEDULE
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** How the screen snapshot's memory is written to preferences and read back. */
class SnapshotCodecTest {

    @Test fun `a history survives encode and decode`() {
        val all = listOf(
            GroupStateSnapshot(10L, QUEUE, linkedMapOf("g1" to true, "g2" to false)),
            GroupStateSnapshot(11L, SCHEDULE, linkedMapOf("g1" to false)),
        )
        assertEquals(all, SnapshotCodec.decode(SnapshotCodec.encode(all)))
    }

    @Test fun `open and closed are told apart`() {
        val s = GroupStateSnapshot(1L, QUEUE, linkedMapOf("open" to true, "closed" to false))
        val back = SnapshotCodec.decode(SnapshotCodec.encode(listOf(s))).single()
        assertEquals(true, back.groups["open"])
        assertEquals(false, back.groups["closed"])
    }

    @Test fun `a snapshot with no groups survives`() {
        val s = GroupStateSnapshot(1L, SCHEDULE, emptyMap())
        assertEquals(listOf(s), SnapshotCodec.decode(SnapshotCodec.encode(listOf(s))))
    }

    @Test fun `nothing stored decodes to nothing`() {
        assertTrue(SnapshotCodec.decode(null).isEmpty())
        assertTrue(SnapshotCodec.decode("").isEmpty())
        assertEquals("", SnapshotCodec.encode(emptyList()))
    }

    @Test fun `a malformed record is skipped and the good ones kept`() {
        val good = GroupStateSnapshot(5L, QUEUE, linkedMapOf("g" to true))
        val raw = "garbage\u001E" + SnapshotCodec.encode(listOf(good)) + "\u001E" + "x\u001FNO_TAB\u001F"
        assertEquals(listOf(good), SnapshotCodec.decode(raw))
    }

    @Test fun `a bad open flag drops that record`() {
        assertTrue(SnapshotCodec.decode("1\u001FQUEUE\u001Fg\u001C7").isEmpty())
    }

    @Test fun `order is kept`() {
        val all = (1L..4L).map { GroupStateSnapshot(it, QUEUE, linkedMapOf("g$it" to true)) }
        assertEquals(all.map { it.id }, SnapshotCodec.decode(SnapshotCodec.encode(all)).map { it.id })
    }
}
