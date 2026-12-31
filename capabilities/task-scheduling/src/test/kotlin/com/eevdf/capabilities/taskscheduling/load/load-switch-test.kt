package com.eevdf.capabilities.taskscheduling

import com.eevdf.kernel.eventbus.BusLog
import com.eevdf.kernel.network.AccessRules
import com.eevdf.kernel.network.CoreRouter
import com.eevdf.kernel.network.Node
import com.eevdf.kernel.supervisor.Supervisor
import org.junit.Assert.assertEquals
import org.junit.Test

class LoadSwitchTest {

    private val t0 = 1_800_000_000_000L
    private val hour = 3_600_000L
    private val half = Effort.even(50.0)
    private fun ask(before: Load?, since: Long, now: Long) = answerLoad(LoadQuestion("t", before, since, half, now))

    @Test fun `never ran, rests, runs`() {
        assertEquals(0.0, ask(null, 0, t0).shown, 0.0)
        assertEquals(LoadRule.shown(LoadRule.rested(Load(t0, half), t0 + hour).effort), ask(Load(t0, half), 0, t0 + hour).shown, 0.0)
        assertEquals(LoadRule.shown(LoadRule.afterRun(null, t0, t0 + hour, half).effort), ask(null, t0, t0 + hour).shown, 0.0)
    }

    @Test fun `a stored load stays until one is not right, then all are worked out anew`() {
        fun run(n: Int, stored: Effort?) = LoadRun(t0 + n * 10 * hour, t0 + (n * 10 + 1) * hour, stored)
        val right = LoadRule.after((0..3).map { run(it, null) }, null, half)
        val lower = right.map { Effort(it.cognitive * 0.9, it.physical * 0.9, it.emotional * 0.9) }        // the sliders were lower then
        assertEquals(lower, LoadRule.after((0..3).map { run(it, lower[it]) }, null, half))
        val mended = LoadRule.after(listOf(run(0, lower[0]), run(1, half), run(2, lower[2]), run(3, lower[3])), null, half)
        assertEquals(lower[0], mended[0])
        assertEquals(LoadRule.after((1..3).map { run(it, null) }, Load(run(0, null).end, lower[0]), half), mended.drop(1))
    }

    @Test fun `it answers through its sockets, and without the box says that it does not know`() {
        val net = CoreRouter(Supervisor(), BusLog(), AccessRules.fromManifests(listOf(TaskSchedulingManifest)))
        val port = net.port(Node("task-scheduling", "x.kt"))
        val read = port.connect(LoadPlug.READ)
        val count = port.connect(LoadPlug.COUNT)
        val runs = LoadRuns("t", null, listOf(LoadRun(t0, t0 + hour, null)), half)
        assertEquals(false to false, read.ask(LoadQuestion("t", null, 0, half, t0)).known to count.ask(runs).known)
        SchedulerStart(net)
        assertEquals(true, read.ask(LoadQuestion("t", null, 0, half, t0)).known)
        assertEquals(LoadRule.afterRun(null, t0, t0 + hour, half).effort, count.ask(runs).after.single())
    }
}
