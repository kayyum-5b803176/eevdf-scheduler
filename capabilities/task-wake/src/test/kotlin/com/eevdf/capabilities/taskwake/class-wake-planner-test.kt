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
import com.eevdf.kernel.eventbus.ClassWakeCause
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** When a deadline / realtime task is going to become runnable — the alarm's schedule. */
class ClassWakePlannerTest {

    /** The real deadline box. */
    private val line = CoreRouter(Supervisor(), BusLog()).let { SchedulerStart(it); it.port(Node("task-wake", "test.kt")).connect(DeadlinePlug.READ) }
    private val box: (Task, Long) -> DeadlineAnswer = { task, now -> line.ask(task.deadlineQuestion(now)) }

    /** The real realtime box. */
    private val windows = CoreRouter(Supervisor(), BusLog()).let { SchedulerStart(it); it.port(Node("task-wake", "test.kt")).connect(RealtimePlug.READ) }
    private val rtBox: (Task, Long) -> RealtimeAnswer = { task, now -> windows.ask(task.realtimeQuestion(now)) }

    private fun t(
        id: String, cls: String = "fair_sched_class", parent: String? = null, group: Boolean = false,
        sleepUntil: Long = 0L, done: Boolean = false,
        dlPeriodStart: Long = 0L, dlPeriod: Long = 10L,
    ) = Task(
        id = id, name = id, priority = 4, timeSliceSeconds = 60L,
        parentId = parent, isGroup = group, sleepUntilEpoch = sleepUntil, isCompleted = done,
        schedulerClass = cls,
        dlRuntimeSeconds = if (cls == "dl_sched_class") 3L else 0L,
        dlDeadlineSeconds = if (cls == "dl_sched_class") 8L else 0L,
        dlPeriodSeconds = if (cls == "dl_sched_class") dlPeriod else 0L,
        dlPeriodStartEpoch = dlPeriodStart,
        rtActiveDays = if (cls == "rt_sched_class") 0b1111111 else 0,
        rtSliceTimeoutSeconds = if (cls == "rt_sched_class") 3_600L else 0L,
    )

    /** No group sleeps. */
    private val awake = SleepView(emptySet(), emptySet())

    private val dl = "dl_sched_class"
    private val rt = "rt_sched_class"

    /** A stand-in for the wall clock: every realtime window opens on the next whole second. */
    private val rtOpensSoon: (Task, Long) -> Long? = { _, after -> (after / 1_000L + 1L) * 1_000L }

    private val neverCloses: (Task, Long) -> Long? = { _, _ -> null }

    @Test fun `a deadline task transitions at its next period boundary`() {
        val got = ClassWakePlanner.transitionsAfter(listOf(t("d", dl, dlPeriodStart = 1_000L)), awake, 1_000L, rtOpensSoon, deadlineOf = box)
        assertEquals(listOf(ClassWakePlanner.Transition(11_000L, "d", ClassWakeCause.DL_PERIOD_STARTED)), got)
    }

    @Test fun `a deadline task whose accounting never started has no transition`() {
        assertTrue(ClassWakePlanner.transitionsAfter(listOf(t("d", dl)), awake, 0L, rtOpensSoon, deadlineOf = box).isEmpty())
    }

    @Test fun `a realtime task transitions when its window opens`() {
        val got = ClassWakePlanner.transitionsAfter(listOf(t("r", rt)), awake, 2_000L, rtOpensSoon, deadlineOf = box)
        assertEquals(listOf(ClassWakePlanner.Transition(3_000L, "r", ClassWakeCause.RT_WINDOW_OPENED)), got)
    }

    @Test fun `a realtime opening is planned on its whole second, not up to a second late`() {
        // the realtime box counts whole seconds from "now", so it answers 1.7 s ahead for a window that opens at 3.000
        val late: (Task, Long) -> Long? = { _, after -> after + 1_700L }
        val got = ClassWakePlanner.transitionsAfter(listOf(t("r", rt)), awake, 2_000L, late, deadlineOf = box)
        assertEquals(3_000L, got.single().atMs)
    }

    @Test fun `the alarm for a realtime opening finds that same opening when it fires`() {
        // plan at 2.300 (opening at 3.000 reported as 3.300), then look up from 1 ms before the target as the fire does
        val skewed: (Task, Long) -> Long? = { _, after -> (after / 1_000L + 1L) * 1_000L + after % 1_000L }
        val target = ClassWakePlanner.nextAlarmAt(listOf(t("r", rt)), awake, 2_300L, skewed, nextRtClose = neverCloses, deadlineOf = box)!!
        assertEquals(3_000L, target)
        val due = ClassWakePlanner.due(listOf(t("r", rt)), awake, target, target, skewed, deadlineOf = box)
        assertEquals(listOf("r"), due.map { it.taskId })
    }

    @Test fun `fair tasks and finished tasks never transition`() {
        val tasks = listOf(t("f"), t("done", dl, dlPeriodStart = 1_000L, done = true), t("rdone", rt, done = true))
        assertTrue(ClassWakePlanner.transitionsAfter(tasks, awake, 0L, rtOpensSoon, deadlineOf = box).isEmpty())
    }

    @Test fun `a sleeping class task is planned at its wake time, not at its own transitions`() {
        val tasks = listOf(t("d", dl, sleepUntil = 9_000L, dlPeriodStart = 1_000L))
        assertEquals(
            listOf(ClassWakePlanner.Transition(9_000L, "d", ClassWakeCause.SLEEP_EXPIRED)),
            ClassWakePlanner.transitionsAfter(tasks, awake, 2_000L, rtOpensSoon, deadlineOf = box),
        )
    }

    @Test fun `a sleeping fair task is not worth an alarm`() {
        assertTrue(ClassWakePlanner.transitionsAfter(listOf(t("f", sleepUntil = 9_000L)), awake, 2_000L, rtOpensSoon, deadlineOf = box).isEmpty())
    }

    @Test fun `a sleeping group is worth an alarm only when it holds a class task`() {
        val withRt = listOf(t("g", group = true, sleepUntil = 9_000L), t("c", rt, parent = "g"))
        val withoutRt = listOf(t("g", group = true, sleepUntil = 9_000L), t("c", parent = "g"))
        // only the group's wake: the child is hidden until then, so its own window opening is not an alarm
        assertEquals(listOf("g"), ClassWakePlanner.transitionsAfter(withRt, SleepView(held = setOf("c"), holding = setOf("g")), 2_000L, rtOpensSoon, deadlineOf = box).map { it.taskId })
        assertTrue(ClassWakePlanner.transitionsAfter(withoutRt, awake, 2_000L, rtOpensSoon, deadlineOf = box).isEmpty())
    }

    @Test fun `a sleeping group that holds a class task through a hardlink is worth an alarm too`() {
        val tasks = listOf(t("g", group = true, sleepUntil = 9_000L), t("home", group = true, sleepUntil = 50_000L), t("c", rt, parent = "home"))
        val got = ClassWakePlanner.transitionsAfter(tasks, SleepView(held = setOf("c"), holding = setOf("g", "home")), 2_000L, rtOpensSoon, deadlineOf = box)
        assertEquals(listOf("g" to 9_000L, "home" to 50_000L), got.map { it.taskId to it.atMs })
    }

    @Test fun `a group with a realtime class of its own transitions when its window opens`() {
        val got = ClassWakePlanner.transitionsAfter(listOf(t("g", rt, group = true)), awake, 2_000L, rtOpensSoon, deadlineOf = box)
        assertEquals(listOf(ClassWakePlanner.Transition(3_000L, "g", ClassWakeCause.RT_WINDOW_OPENED)), got)
    }

    @Test fun `a group with a deadline class of its own transitions at its period boundary`() {
        val got = ClassWakePlanner.transitionsAfter(listOf(t("g", dl, group = true, dlPeriodStart = 1_000L)), awake, 1_000L, rtOpensSoon, deadlineOf = box)
        assertEquals(listOf(ClassWakePlanner.Transition(11_000L, "g", ClassWakeCause.DL_PERIOD_STARTED)), got)
    }

    @Test fun `an ordinary group never transitions`() {
        assertTrue(ClassWakePlanner.transitionsAfter(listOf(t("g", group = true)), awake, 2_000L, rtOpensSoon, deadlineOf = box).isEmpty())
    }

    @Test fun `a sleeping group that has a class of its own is worth an alarm`() {
        val tasks = listOf(t("g", rt, group = true, sleepUntil = 9_000L))
        assertEquals(listOf("g"), ClassWakePlanner.transitionsAfter(tasks, awake, 2_000L, rtOpensSoon, deadlineOf = box).map { it.taskId })
    }

    @Test fun `a class task under an awake group still transitions on its own`() {
        val tasks = listOf(t("g", group = true), t("c", rt, parent = "g"))
        assertEquals(listOf("c"), ClassWakePlanner.transitionsAfter(tasks, awake, 2_000L, rtOpensSoon, deadlineOf = box).map { it.taskId })
    }

    @Test fun `a sleep time already past is not a future transition`() {
        assertTrue(ClassWakePlanner.transitionsAfter(listOf(t("d", dl, sleepUntil = 1_000L)), awake, 2_000L, rtOpensSoon, deadlineOf = box).isEmpty())
    }

    @Test fun `the next alarm is the earliest transition, null when there is none`() {
        val tasks = listOf(t("late", dl, dlPeriodStart = 1_000L, dlPeriod = 100L), t("soon", dl, dlPeriodStart = 1_000L))
        assertEquals(11_000L, ClassWakePlanner.nextAlarmAt(tasks, awake, 2_000L, rtOpensSoon, nextRtClose = neverCloses, deadlineOf = box))
        assertNull(ClassWakePlanner.nextAlarmAt(listOf(t("f")), awake, 2_000L, rtOpensSoon, nextRtClose = neverCloses, deadlineOf = box))
    }

    // ── Closing: a waiting wake's window ends ─────────────────────────────────

    /** A stand-in for the wall clock: every open window closes 2.4 s after the instant asked about. */
    private val rtClosesSoon: (Task, Long) -> Long? = { _, after -> after + 2_400L }

    @Test fun `a watched realtime task gets a closing alarm a second past the whole second its window ends`() {
        // asked at 1.000, the window ends at 3.400 by the stand-in: the whole second is 3.000, plus one = 4.000
        assertEquals(4_000L, ClassWakePlanner.nextCloseAfter(listOf(t("r", rt)), 1_000L, setOf("r"), rtClosesSoon))
    }

    @Test fun `a task nobody is waiting on gets no closing alarm`() {
        assertNull(ClassWakePlanner.nextCloseAfter(listOf(t("r", rt)), 1_000L, emptySet(), rtClosesSoon))
        assertNull(ClassWakePlanner.nextCloseAfter(listOf(t("r", rt)), 1_000L, setOf("someone-else"), rtClosesSoon))
    }

    @Test fun `only a realtime task has a window to close`() {
        assertNull(ClassWakePlanner.nextCloseAfter(listOf(t("d", dl, dlPeriodStart = 1_000L), t("f")), 1_000L, setOf("d", "f"), rtClosesSoon))
    }

    @Test fun `a finished or sleeping watched task gets none`() {
        val tasks = listOf(t("done", rt, done = true), t("asleep", rt, sleepUntil = 9_000L))
        assertNull(ClassWakePlanner.nextCloseAfter(tasks, 1_000L, setOf("done", "asleep"), rtClosesSoon))
    }

    @Test fun `a window that is not open has nothing to close`() {
        val notOpen: (Task, Long) -> Long? = { _, _ -> null }
        assertNull(ClassWakePlanner.nextCloseAfter(listOf(t("r", rt)), 1_000L, setOf("r"), notOpen))
    }

    @Test fun `the earliest closing of several is taken`() {
        val byTask: (Task, Long) -> Long? = { task, after -> after + if (task.id == "late") 9_000L else 1_000L }
        val tasks = listOf(t("late", rt), t("soon", rt))
        assertEquals(3_000L, ClassWakePlanner.nextCloseAfter(tasks, 1_000L, setOf("late", "soon"), byTask))
    }

    @Test fun `the closing alarm is never at or before the instant asked about`() {
        val instantly: (Task, Long) -> Long? = { _, after -> after }
        val at = ClassWakePlanner.nextCloseAfter(listOf(t("r", rt)), 5_500L, setOf("r"), instantly)!!
        assertTrue(at > 5_500L)
    }

    @Test fun `a transition sooner than any closing sets the alarm`() {
        val farClose: (Task, Long) -> Long? = { _, _ -> 99_000L }
        // the realtime window opens at 3.000; the watched task's closing is far later
        assertEquals(3_000L, ClassWakePlanner.nextAlarmAt(listOf(t("watched", rt)), awake, 2_000L, rtOpensSoon, setOf("watched"), farClose, deadlineOf = box))
    }

    @Test fun `a closing sooner than any transition sets the alarm`() {
        val noOpening: (Task, Long) -> Long? = { _, _ -> null }
        val tasks = listOf(t("watched", rt), t("d", dl, dlPeriodStart = 1_000L))       // the deadline boundary is at 11.000
        assertEquals(4_000L, ClassWakePlanner.nextAlarmAt(tasks, awake, 1_000L, noOpening, setOf("watched"), rtClosesSoon, deadlineOf = box))
    }

    @Test fun `with nothing to open and nothing watched there is no alarm`() {
        assertNull(ClassWakePlanner.nextAlarmAt(listOf(t("f")), awake, 1_000L, rtOpensSoon, emptySet(), rtClosesSoon, deadlineOf = box))
    }

    @Test fun `a late alarm reports every transition from its target up to now, in order`() {
        val tasks = listOf(t("a", dl, dlPeriodStart = 1_000L), t("b", dl, dlPeriodStart = 4_000L))
        // a transitions at 11_000, b at 14_000; the alarm for 11_000 fired late, at 15_000
        val due = ClassWakePlanner.due(tasks, awake, targetMs = 11_000L, nowMs = 15_000L, nextRtOpen = rtOpensSoon, deadlineOf = box)
        assertEquals(listOf("a", "b"), due.map { it.taskId })
        // fired on time, only the first is due
        assertEquals(listOf("a"), ClassWakePlanner.due(tasks, awake, 11_000L, 11_000L, rtOpensSoon, deadlineOf = box).map { it.taskId })
    }

    @Test fun `a deadline that is not known never takes the alarm away, and never moves it later`() {
        assertEquals(listOf(null, 50L, 90L), listOf(ClassWakePlanner.alarmAt(null, 70, 10, true), ClassWakePlanner.alarmAt(50, 70, 10, true), ClassWakePlanner.alarmAt(90, 70, 10, true)))
        assertEquals(listOf(70L, 50L, 70L), listOf(ClassWakePlanner.alarmAt(null, 70, 10, false), ClassWakePlanner.alarmAt(50, 70, 10, false), ClassWakePlanner.alarmAt(90, 70, 10, false)))
        assertEquals("one that is past does not hold the others back", 90L, ClassWakePlanner.alarmAt(90, 70, 80, false))
    }

    @Test fun `without the deadline box the other tasks are still planned`() {
        val dead = CoreRouter(Supervisor(), BusLog()).port(Node("task-wake", "test.kt")).connect(DeadlinePlug.READ)
        val tasks = listOf(
            Task(name = "d", priority = 1, timeSliceSeconds = 60, schedulerClass = "dl_sched_class", dlRuntimeSeconds = 60, dlDeadlineSeconds = 600, dlPeriodStartEpoch = 1_000L),
            Task(name = "s", priority = 1, timeSliceSeconds = 60, schedulerClass = "dl_sched_class", dlRuntimeSeconds = 60, dlDeadlineSeconds = 600, sleepUntilEpoch = 5_000_000L),
        )
        fun causes(of: (Task, Long) -> DeadlineAnswer) = ClassWakePlanner.transitionsAfter(tasks, awake, 2_000L, rtOpensSoon, deadlineOf = of).map { it.cause }.toSet()
        assertEquals(setOf(ClassWakeCause.SLEEP_EXPIRED), causes { t, now -> dead.ask(t.deadlineQuestion(now)) })
        assertEquals(setOf(ClassWakeCause.SLEEP_EXPIRED, ClassWakeCause.DL_PERIOD_STARTED), causes(box))
    }

    @Test fun `the realtime box says when a window opens and closes`() {
        val noon = java.util.Calendar.getInstance().apply { clear(); set(2027, 0, 4, 12, 0, 0) }.timeInMillis
        val r = t("r", rt).copy(rtActivationHour = 11, rtSliceTimeoutSeconds = 7_200L)
        assertEquals(noon + 3_600_000L, ClassWakePlanner.nextRtCloseAfter(r, noon, rtBox))
        assertEquals("open now, so the opening of tomorrow", noon + 23 * 3_600_000L, ClassWakePlanner.nextRtOpenAfter(r, noon, rtBox))
        assertNull(ClassWakePlanner.nextRtCloseAfter(r, noon + 2 * 3_600_000L, rtBox))
        val dead = CoreRouter(Supervisor(), BusLog()).port(Node("task-wake", "test.kt")).connect(RealtimePlug.READ)
        val unknown: (Task, Long) -> RealtimeAnswer = { task, now -> dead.ask(task.realtimeQuestion(now)) }
        assertNull(ClassWakePlanner.nextRtOpenAfter(r, noon, unknown)); assertNull(ClassWakePlanner.nextRtCloseAfter(r, noon, unknown))
    }
}
