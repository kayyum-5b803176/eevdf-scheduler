package com.eevdf.capabilities.taskwake

import com.eevdf.capabilities.taskscheduling.RealtimeAnswer
import com.eevdf.capabilities.taskscheduling.RealtimePlug
import com.eevdf.capabilities.taskscheduling.DeadlineAnswer
import com.eevdf.capabilities.taskscheduling.DeadlinePlug
import com.eevdf.capabilities.taskscheduling.SchedulerStart
import com.eevdf.kernel.eventbus.BusLog
import com.eevdf.kernel.network.CoreRouter
import com.eevdf.kernel.network.Node
import com.eevdf.kernel.supervisor.Supervisor
import com.eevdf.capabilities.taskstorage.Task
import com.eevdf.kernel.eventbus.ClassCloseCause
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The class END alert: a deadline budget spent / a realtime window closed while something of it runs. */
class ClassEndRulesTest {

    /** The real deadline box. */
    private val line = CoreRouter(Supervisor(), BusLog()).let { SchedulerStart(it); it.port(Node("task-wake", "test.kt")).connect(DeadlinePlug.READ) }
    private val box: (Task, Long) -> DeadlineAnswer = { task, now -> line.ask(task.deadlineQuestion(now)) }

    /** The real realtime box. */
    private val windows = CoreRouter(Supervisor(), BusLog()).let { SchedulerStart(it); it.port(Node("task-wake", "test.kt")).connect(RealtimePlug.READ) }
    private val rtBox: (Task, Long) -> RealtimeAnswer = { task, now -> windows.ask(task.realtimeQuestion(now)) }

    private val dl = "dl_sched_class"
    private val rt = "rt_sched_class"
    private val start = 1_000_000_000_000L          // when the run began
    private val now = start + 1_000L

    private fun t(
        id: String, cls: String = "fair_sched_class", parent: String? = null, group: Boolean = false,
        dlRuntime: Long = 360L, dlUsed: Long = 0L, dlPeriodStart: Long = 0L, dlPeriod: Long = 3_600L,
    ) = Task(
        id = id, name = id, priority = 4, timeSliceSeconds = 60L, parentId = parent, isGroup = group,
        schedulerClass = cls,
        dlRuntimeSeconds = if (cls == dl) dlRuntime else 0L,
        dlDeadlineSeconds = if (cls == dl) dlPeriod else 0L,
        dlPeriodSeconds = if (cls == dl) dlPeriod else 0L,
        dlPeriodStartEpoch = dlPeriodStart,
        dlRuntimeUsedSeconds = dlUsed,
        // Open every day, all day, for 7 days: active whatever the wall clock says.
        rtActiveDays = if (cls == rt) 0b1111111 else 0,
        rtSliceTimeoutSeconds = if (cls == rt) 604_800L else 0L,
    )

    private fun ends(
        tasks: List<Task>, running: String?, dlOn: Boolean = true, rtOn: Boolean = true, at: Long = now,
        close: (Task, Long) -> Long? = { _, after -> after + 5_500L },
    ) = ClassEndRules.endsFor(tasks, running, start, at, dlOn, rtOn, close, deadlineOf = box, realtimeOf = rtBox)

    // ── deadline ──────────────────────────────────────────────────────────────

    @Test fun `a 6 minute budget is spent 6 minutes after the run began`() {
        val got = ends(listOf(t("d", dl)), "d")
        assertEquals(listOf(ClassEndRules.End("d", ClassEndRules.Kind.DL_BUDGET_SPENT, start + 360_000L)), got)
    }

    @Test fun `budget already used counts - only what is left`() {
        val d = t("d", dl, dlUsed = 100L, dlPeriodStart = start - 1_000_000L)      // 1000 s into a 3600 s period, 100 s used
        assertEquals(start + 260_000L, ClassEndRules.dlEnd(box(d, start), start))
    }

    @Test fun `a budget already spent when the run began is not an end`() {
        val d = t("d", dl, dlUsed = 360L, dlPeriodStart = start - 1_000_000L)
        assertNull(ClassEndRules.dlEnd(box(d, start), start))
    }

    @Test fun `a budget that would outlast the period is replenished first - no end`() {
        val d = t("d", dl, dlPeriodStart = start - 3_500_000L)                     // 3500 s into a 3600 s period, 360 s left of budget
        assertNull(ClassEndRules.dlEnd(box(d, start), start))
    }

    @Test fun `a running child of a deadline group ends the GROUP's budget`() {
        val tasks = listOf(t("g", dl, group = true), t("kid", parent = "g"))
        assertEquals(listOf(ClassEndRules.End("g", ClassEndRules.Kind.DL_BUDGET_SPENT, start + 360_000L)), ends(tasks, "kid"))
    }

    @Test fun `a deadline task that is not running, or not above the running task, never ends`() {
        val tasks = listOf(t("d", dl), t("other"))
        assertTrue(ends(tasks, "other").isEmpty())
        assertTrue(ends(tasks, null).isEmpty())
    }

    @Test fun `ends of nested class tasks are all reported, earliest first`() {
        val tasks = listOf(t("outer", dl, group = true, dlRuntime = 600L), t("inner", dl, parent = "outer", group = true, dlRuntime = 120L), t("leaf", parent = "inner"))
        assertEquals(listOf("inner", "outer"), ends(tasks, "leaf").map { it.taskId })
    }

    // ── realtime ──────────────────────────────────────────────────────────────

    @Test fun `a realtime window closing while its task runs is an end, a second past the closing`() {
        val got = ends(listOf(t("r", rt)), "r")
        assertEquals(1, got.size)
        assertEquals(ClassEndRules.Kind.RT_WINDOW_CLOSED, got[0].kind)
        assertEquals(0L, got[0].atMs % 1_000L)                                      // on a whole second
        assertTrue(got[0].atMs > now + 5_500L)                                      // past the closing
    }

    @Test fun `a running child of a realtime group ends the group's window`() {
        val tasks = listOf(t("g", rt, group = true), t("kid", parent = "g"))
        assertEquals(listOf("g"), ends(tasks, "kid").map { it.taskId })
    }

    @Test fun `a window with no closing in sight is not an end`() {
        assertTrue(ends(listOf(t("r", rt)), "r", close = { _, _ -> null }).isEmpty())
    }

    // ── switches ──────────────────────────────────────────────────────────────

    @Test fun `each class alert has its own switch`() {
        val tasks = listOf(t("g", dl, group = true), t("r", rt, parent = "g"))
        assertEquals(listOf("g"), ends(tasks, "r", rtOn = false).map { it.taskId })
        assertEquals(listOf("r"), ends(tasks, "r", dlOn = false).map { it.taskId })
        assertTrue(ends(tasks, "r", dlOn = false, rtOn = false).isEmpty())
    }

    @Test fun `a run with no start time has no ends`() {
        assertTrue(ClassEndRules.endsFor(listOf(t("d", dl)), "d", 0L, now, true, true, { _, _ -> null }, deadlineOf = box, realtimeOf = rtBox).isEmpty())
    }

    // ── text and storage ──────────────────────────────────────────────────────

    @Test fun `card text says what ended and what runs`() {
        assertEquals("Deadline budget spent", ClassEndRules.titleText(ClassEndRules.Kind.DL_BUDGET_SPENT))
        assertEquals("Realtime window closed", ClassEndRules.titleText(ClassEndRules.Kind.RT_WINDOW_CLOSED))
        assertEquals("budget used up · \"Draft\" is running", ClassEndRules.subtitleText(ClassEndRules.Kind.DL_BUDGET_SPENT, "Report", "Draft", false))
        assertEquals("window ended · \"Standup\" is still running", ClassEndRules.subtitleText(ClassEndRules.Kind.RT_WINDOW_CLOSED, "Standup", "Standup", true))
    }

    @Test fun `a pending end survives the store and keeps its episode`() {
        val p = PendingClassEnd("task-1", ClassEndRules.Kind.RT_WINDOW_CLOSED, 123_000L, shown = true)
        assertEquals(p, ClassWakeCodec.decodeEnd(ClassWakeCodec.encodeEnd(p)))
        assertEquals("END_RT_WINDOW_CLOSED:task-1:123000", p.episode)
        assertNull(ClassWakeCodec.decodeEnd("garbage"))
        assertNull(ClassWakeCodec.decodeEnd("a\u001FNOPE\u001F1\u001F0"))
    }

    @Test
    fun theKernelCauseMirrorsTheKindByName() {
        // The coordinator maps one to the other with valueOf(name): they must stay the same set, in the same words.
        assertEquals(ClassEndRules.Kind.values().map { it.name }.toSet(), ClassCloseCause.values().map { it.name }.toSet())
    }
}
