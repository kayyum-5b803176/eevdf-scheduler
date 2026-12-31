package com.eevdf.capabilities.taskscheduling

import com.eevdf.kernel.eventbus.BusLog
import com.eevdf.kernel.network.AccessRules
import com.eevdf.kernel.network.CoreRouter
import com.eevdf.kernel.network.Node
import com.eevdf.kernel.supervisor.Supervisor
import org.junit.Assert.assertEquals
import org.junit.Test

class QuotaSwitchTest {

    private val now = 1_800_000_000_000L
    private fun ask(limit: Long, used: Long, at: Long = now) = answerQuota(QuotaQuestion("t", limit, 3600, at, used, now))

    @Test fun `no limit, no quota`() = assertEquals(QuotaState.NONE, ask(0, 500).state)

    @Test fun `normal, nearly and over`() {
        assertEquals(listOf(QuotaState.NORMAL, QuotaState.NEARLY, QuotaState.OVER), listOf(479L, 480L, 600L).map { ask(600, it).state })
    }

    @Test fun `left, beyond and percent`() {
        assertEquals("480 0 20", ask(600, 120).let { "${it.leftSeconds} ${it.beyondSeconds} ${it.percent}" })
        assertEquals("0 300 50", ask(600, 900).let { "${it.leftSeconds} ${it.beyondSeconds} ${it.percent}" })
    }

    @Test fun `over, it says when it is back`() {
        val back = ask(600, 660).backInMs
        assertEquals(QuotaState.OVER, answerQuota(QuotaQuestion("t", 600, 3600, now, 660, now + back - 1000)).state)
        assertEquals(QuotaState.NEARLY, answerQuota(QuotaQuestion("t", 600, 3600, now, 660, now + back)).state)
    }

    @Test fun `it answers through its socket, by the app's own rules`() {
        val net = CoreRouter(Supervisor(), BusLog(), AccessRules.fromManifests(listOf(TaskSchedulingManifest)))
        SchedulerStart(net)
        assertEquals(480L, net.port(Node("task-scheduling", "x.kt")).connect(QuotaPlug.READ).ask(QuotaQuestion("t", 600, 3600, now, 120, now)).leftSeconds)
        assertEquals(true, "quota" in net.sockets().map { it.folder }.toSet())
    }

    @Test fun `the use after many runs, and unknown without the box`() {
        val runs = QuotaRuns("t", listOf(RunEnd(now, 600), RunEnd(now + 1_800_000, 60)), 600, 3600)
        val net = CoreRouter(Supervisor(), BusLog(), AccessRules.OPEN)
        val line = net.port(Node("task-storage", "x.kt")).connect(QuotaPlug.COUNT)
        assertEquals(false, line.ask(runs).known)
        SchedulerStart(net)
        assertEquals("true 360 1800000", line.ask(runs).let { "${it.known} ${it.seconds} ${it.at - now}" })
    }
}
