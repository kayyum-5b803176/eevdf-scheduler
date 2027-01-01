package com.eevdf.capabilities.taskscheduling

import com.eevdf.capabilities.logicgate.GateQuestion
import com.eevdf.kernel.eventbus.BusLog
import com.eevdf.kernel.network.AccessRules
import com.eevdf.kernel.network.CoreRouter
import com.eevdf.kernel.network.Node
import com.eevdf.kernel.supervisor.Supervisor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pure rules for task sleep / wake — hiding, group subtrees, wake ordering. */
class SleepRulesTest {

    private fun t(id: String, parent: String? = null, until: Long = 0L) = Entry(id, parent, sleepUntilEpoch = until)

    @Test fun `awake task is visible and own sleep hides it`() {
        val all = listOf(t("a"), t("b", until = 5_000L))
        assertEquals(listOf("a"), awake(all).map { it.id })
    }

    @Test fun `what is in a sleeping group is not away itself, the hardlink box says who is hidden with it`() {
        val all = listOf(t("g", until = 9_000L), t("c1", parent = "g"), t("other"))
        assertEquals(setOf("g"), SleepRules.away(all, emptySet()))
    }

    @Test fun `child with its own sleep stays separate from the group's`() {
        val all = listOf(t("g"), t("c", parent = "g", until = 7_000L), t("d", parent = "g"))
        assertEquals(listOf("g", "d"), awake(all).map { it.id })
    }

    @Test fun `nothing asleep returns the same list`() {
        val all = listOf(t("a"), t("b"))
        assertTrue(awake(all) === all)
    }

    @Test fun `dueForWake only returns expired sleepers`() {
        val all = listOf(t("a", until = 1_000L), t("b", until = 9_000L), t("c"))
        assertEquals(listOf("a"), SleepRules.dueForWake(all, emptySet(), nowMs = 5_000L).map { it.id })
        assertTrue(SleepRules.dueForWake(all, emptySet(), nowMs = 500L).isEmpty())
    }

    @Test fun `expired child held by a still-sleeping group is not due`() {
        val all = listOf(t("g", until = 9_000L), t("c", parent = "g", until = 1_000L))
        assertTrue(SleepRules.dueForWake(all, setOf("c"), nowMs = 5_000L).isEmpty())
        assertEquals("it has another place", listOf("c"), SleepRules.dueForWake(all, emptySet(), nowMs = 5_000L).map { it.id })
    }

    @Test fun `parent is woken before its expired child`() {
        val all = listOf(t("c", parent = "g", until = 1_000L), t("g", until = 2_000L))
        // pass 1: only the group (the child is still behind it)
        assertEquals(listOf("g"), SleepRules.dueForWake(all, setOf("c"), nowMs = 5_000L).map { it.id })
        // once the group is awake the child becomes due
        val woken = all.map { if (it.id == "g") it.copy(sleepUntilEpoch = 0L) else it }
        assertEquals(listOf("c"), SleepRules.dueForWake(woken, emptySet(), nowMs = 5_000L).map { it.id })
    }

    @Test fun `sleep roots skip children already covered by a sleeping group`() {
        val all = listOf(
            t("g", until = 9_000L),
            t("c", parent = "g", until = 4_000L),    // own sleep, but under a sleeping group
            t("x", until = 3_000L),
            t("awake"),
        )
        assertEquals(listOf("x", "g"), SleepRules.sleepRoots(all).map { it.id })   // soonest first
    }

    @Test fun `parent cycle does not hang`() {
        val a = t("a", parent = "b"); val b = t("b", parent = "a", until = 1_000L)
        SleepRules.away(listOf(a, b), emptySet())
        SleepRules.dueForWake(listOf(a, b), emptySet(), nowMs = 2_000L)
    }

    @Test fun `it answers through its sockets, and without the box says that it does not know`() {
        val net = CoreRouter(Supervisor(), BusLog(), AccessRules.fromManifests(listOf(TaskSchedulingManifest)))
        val port = net.port(Node("task-scheduling", "x.kt"))
        val sleep = port.connect(SleepPlug.GIVE)
        val wake = port.connect(SleepPlug.WAKE)
        val all = listOf(t("a"), t("g", until = 3_000L), t("c", parent = "g", until = 1_000L), t("b", until = 9_000L))
        val asked = GateQuestion(all.map { it.id }, emptyList(), all, 5_000L)
        assertEquals(false to false, sleep.ask(asked).known to wake.ask(WakeQuestion(all, setOf("c"), 5_000L)).known)
        SchedulerStart(net)
        assertEquals(setOf("g", "c", "b"), sleep.ask(asked).yes)
        val answer = wake.ask(WakeQuestion(all, setOf("c"), 5_000L))
        assertEquals(listOf("g") to listOf("g", "b"), answer.due to answer.sleepers)
        assertEquals(emptyList<String>(), wake.ask(WakeQuestion(listOf(t("a")), emptySet(), 5_000L)).sleepers)
    }
}

/** A small stand-in for a task. */
internal data class Entry(
    override val id: String, override val parentId: String?, override val createdAt: Long = 0L, override val isCompleted: Boolean = false,
    override val sleepUntilEpoch: Long = 0L, override val semaphoreEnabled: Boolean = false, override val semaphoreLimit: Int = SlotLimit.DEFAULT,
    override var semaphoreHeld: Boolean = false, override var semaphoreQueuedAt: Long = 0L,
) : QueueEntry

/** Who is not away itself. */
internal fun <T : QueueEntry> awake(all: List<T>): List<T> = SleepRules.away(all, WaitingTasks.queuePositions(all).keys).let { ids -> if (ids.isEmpty()) all else all.filter { it.id !in ids } }
