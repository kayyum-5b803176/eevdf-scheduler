package com.eevdf.capabilities.taskscheduling

import com.eevdf.kernel.eventbus.BusLog
import com.eevdf.kernel.network.CoreRouter
import com.eevdf.kernel.network.Node
import com.eevdf.kernel.supervisor.Supervisor
import org.junit.Assert.assertEquals
import org.junit.Test

class DeadlineSwitchTest {

    private val t0 = 1_800_000_000_000L
    private fun ask(budget: Long = 100, deadline: Long = 200, period: Long = 0, start: Long = t0, used: Long = 0, after: Long = 0) =
        answerDeadline(DeadlineQuestion("t", budget, deadline, period, start, used, t0 + after * 1_000))

    @Test fun `without a budget or a deadline there is none`() =
        assertEquals(listOf(DeadlineState.NONE, DeadlineState.NONE, DeadlineState.ACTIVE), listOf(ask(budget = 0), ask(deadline = 0), ask()).map { it.state })

    @Test fun `the period is as long as the deadline when it is not set`() {
        assertEquals(t0 + 200_000, ask().nextPeriodAt)
        assertEquals(t0 + 500_000, ask(period = 500).nextPeriodAt)
    }

    @Test fun `never started, the budget is full whatever is stored`() {
        val answer = ask(start = 0, used = 999)
        assertEquals("ACTIVE 100 0 0", "${answer.state} ${answer.leftSeconds} ${answer.newPeriodInSeconds} ${answer.nextPeriodAt}")
    }

    @Test fun `spent inside the period, full again after it`() {
        assertEquals("SPENT 0 100", ask(used = 100, after = 100).let { "${it.state} ${it.leftSeconds} ${it.newPeriodInSeconds}" })
        assertEquals("ACTIVE 100 0", ask(used = 100, after = 200).let { "${it.state} ${it.leftSeconds} ${it.newPeriodInSeconds}" })
    }

    @Test fun `the deadline is in the period that now is in`() = assertEquals(t0 + 400_000 + 200_000, ask(after = 450).deadlineAt)

    @Test fun `counted through the socket, and unknown without the box`() {
        val net = CoreRouter(Supervisor(), BusLog())
        val line = net.port(Node("task-storage", "x.kt")).connect(DeadlinePlug.COUNT)
        val runs = DeadlineRuns("t", listOf(RunEnd(t0 + 10_000, 10), RunEnd(t0 + 250_000, 30)), 100, 200, 0, t0)
        assertEquals(false, line.ask(runs).known)
        SchedulerStart(net)
        assertEquals("true ${t0 + 200_000} 30", line.ask(runs).let { "${it.known} ${it.periodStart} ${it.seconds}" })
        assertEquals("true 0 0", line.ask(DeadlineRuns("t", runs.runs, 100, 200, 0, 0)).let { "${it.known} ${it.periodStart} ${it.seconds}" })
    }
}
