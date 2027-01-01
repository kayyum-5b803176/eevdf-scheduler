package com.eevdf.capabilities.taskscheduling

import com.eevdf.kernel.eventbus.BusLog
import com.eevdf.kernel.network.AccessRules
import com.eevdf.kernel.network.CoreRouter
import com.eevdf.kernel.network.Node
import com.eevdf.kernel.supervisor.Supervisor
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Calendar

class RealtimeSwitchTest {

    /** A Monday at [hour]:[minute], in the time zone of this computer. */
    private fun monday(hour: Int, minute: Int = 0) = Calendar.getInstance().apply { clear(); set(2027, Calendar.JANUARY, 4, hour, minute, 0) }.timeInMillis
    private val hourMs = 3_600_000L
    private fun ask(now: Long, days: Int = RealtimeDays.MON, at: Long = 9 * 3_600L, length: Long = 3_600L) = answerRealtime(RealtimeQuestion("t", days, at, length, now))
    private fun RealtimeAnswer.text() = "$state $closesInMs ${if (opensInMs == Long.MAX_VALUE) "never" else opensInMs}"

    @Test fun `open, closed, and none`() {
        assertEquals("OPEN ${hourMs / 2} 0", ask(monday(9, 30)).text())
        assertEquals("CLOSED 0 ${2 * hourMs}", ask(monday(7)).text())
        assertEquals("CLOSED 0 ${7 * 24 * hourMs - hourMs}", ask(monday(10)).text())
        assertEquals(listOf("NONE 0 never", "NONE 0 never"), listOf(ask(monday(9), days = 0), ask(monday(9), length = 0)).map { it.text() })
    }

    @Test fun `a window that goes on after midnight`() {
        assertEquals("OPEN $hourMs 0", ask(monday(1), days = RealtimeDays.SUN, at = 23 * 3_600L, length = 3 * 3_600L).text())
    }

    @Test fun `it answers through its socket, and without the box says that it does not know`() {
        val net = CoreRouter(Supervisor(), BusLog(), AccessRules.fromManifests(listOf(TaskSchedulingManifest)))
        val line = net.port(Node("task-scheduling", "x.kt")).connect(RealtimePlug.READ)
        val question = RealtimeQuestion("t", RealtimeDays.ALL, 0L, 86_400L, monday(12))
        assertEquals(RealtimeState.UNKNOWN, line.ask(question).state)
        SchedulerStart(net)
        assertEquals(RealtimeState.OPEN, line.ask(question).state)
    }
}
