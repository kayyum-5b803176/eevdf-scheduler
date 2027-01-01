package com.eevdf.capabilities.taskscheduling

import com.eevdf.kernel.eventbus.BusLog
import com.eevdf.kernel.network.AccessRules
import com.eevdf.kernel.network.CoreRouter
import com.eevdf.kernel.network.Node
import com.eevdf.kernel.supervisor.Supervisor
import org.junit.Assert.assertEquals
import org.junit.Test

class FairSwitchTest {

    private fun t(id: String, vrt: Double, group: Boolean = false) =
        SchedTask(id = id, parentId = null, isGroup = group, isCompleted = false, isRunning = false, priority = 4, timeSliceSeconds = 60L, vruntime = vrt)

    @Test fun `it answers through its sockets, and without the box says that it does not know`() {
        val net = CoreRouter(Supervisor(), BusLog(), AccessRules.fromManifests(listOf(TaskSchedulingManifest)))
        val port = net.port(Node("task-scheduling", "x.kt"))
        val lag = port.connect(FairPlug.LAG); val place = port.connect(FairPlug.PLACE); val leave = port.connect(FairPlug.LEAVE); val rank = port.connect(FairPlug.RANK)
        val a = t("a", 0.0, group = true); val b = t("b", 10.0, group = true); val all = listOf(a, b)
        fun known() = listOf(lag.ask(LagQuestion(all)).known, place.ask(PlaceQuestion(t("n", 0.0), all, null)).known, leave.ask(LeaveQuestion(a, all)).known, rank.ask(RankQuestion(all)).known)
        assertEquals(listOf(false, false, false, false), known())
        SchedulerStart(net)
        assertEquals(listOf(true, true, true, true), known())
        assertEquals(listOf(20.0, 0.0, 15.0), lag.ask(LagQuestion(all)).line.getValue("a").let { listOf(it.lag, it.eligibleTime, it.virtualDeadline) })
        assertEquals("a new one starts at the average", 5.0, place.ask(PlaceQuestion(t("n", 0.0), all, null)).vruntime, 1e-9)
        assertEquals(Placement.wakeVruntime(t("n", 0.0), 8.0, all), place.ask(PlaceQuestion(t("n", 0.0), all, 8.0)).vruntime, 0.0)
        assertEquals(20.0, leave.ask(LeaveQuestion(a, all)).lag, 1e-9)
        assertEquals(mapOf("a" to 1, "b" to -1), rank.ask(RankQuestion(all)).rank)
    }
}
