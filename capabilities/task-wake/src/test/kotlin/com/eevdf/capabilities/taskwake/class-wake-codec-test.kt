package com.eevdf.capabilities.taskwake

import com.eevdf.kernel.eventbus.ClassWakeCause
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The text form of what the class-wake store keeps. */
class ClassWakeCodecTest {

    @Test fun `a pending wake survives encode and decode`() {
        val p = PendingClassWake("task-1", ClassWakeCause.RT_WINDOW_OPENED, 1_700_000_000_000L, shown = true)
        assertEquals(p, ClassWakeCodec.decode(ClassWakeCodec.encode(p)))
    }

    @Test fun `every cause round-trips`() {
        ClassWakeCause.values().forEach {
            val p = PendingClassWake("t", it, 5L)
            assertEquals(p, ClassWakeCodec.decode(ClassWakeCodec.encode(p)))
        }
    }

    @Test fun `a malformed entry is dropped, not thrown`() {
        assertNull(ClassWakeCodec.decode("garbage"))
        assertNull(ClassWakeCodec.decode("a\u001FNO_SUCH_CAUSE\u001F5\u001F0"))
        assertNull(ClassWakeCodec.decode("a\u001FSLEEP_EXPIRED\u001Fnot-a-number\u001F0"))
    }

    @Test fun `the episode names cause, task and instant`() {
        assertEquals("DL_PERIOD_STARTED:t9:42", PendingClassWake("t9", ClassWakeCause.DL_PERIOD_STARTED, 42L).episode)
    }

    @Test fun `a dismissal round-trips`() {
        val raw = ClassWakeCodec.encodeDismissed("RT_WINDOW_OPENED:t:10", 99L)
        assertEquals("RT_WINDOW_OPENED:t:10" to 99L, ClassWakeCodec.decodeDismissed(raw))
        assertNull(ClassWakeCodec.decodeDismissed("no-separator"))
    }
}
