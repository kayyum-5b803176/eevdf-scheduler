package com.eevdf.capabilities.tasklistscreen

import android.app.Application
import android.content.Context
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.eevdf.capabilities.runhistory.RunLogRepository
import com.eevdf.capabilities.taskstorage.Task
import com.eevdf.capabilities.taskstorage.TaskDatabase
import com.eevdf.capabilities.taskstorage.TaskNews
import com.eevdf.capabilities.taskstorage.TaskRepository
import com.eevdf.kernel.clock.SystemClock
import com.eevdf.kernel.contracts.AlarmRingingQuery
import com.eevdf.kernel.contracts.RingingAlarm
import com.eevdf.kernel.eventbus.EventBus
import com.eevdf.kernel.network.CoreRouter
import com.eevdf.kernel.eventbus.BusLog
import com.eevdf.kernel.eventbus.TaskSelectRequest
import com.eevdf.kernel.eventbus.TimerStateSnapshot
import com.eevdf.kernel.eventbus.Topics
import com.eevdf.kernel.supervisor.Supervisor
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 6.68.0 — the timer owner, driven ONLY through the event bus, exactly the way call-autoswitch drives it. The real
 * [TimerOwnerHost] and the real [TaskViewModel] on an in-memory Room database; nothing is faked except the alarm query.
 *
 * What these lock in:
 *  1. `scheduler.task-select-requested` seats a task by id, by INT slot, or none — and never starts a timer; a slot nobody
 *     holds changes nothing.
 *  2. `timer.start-requested` / `timer.pause-requested` start and pause the CURRENT task, and `timer.state-requested`
 *     answers what is current and whether it runs.
 *  3. The requests of a whole phone call (start: select INT slot, start; end: pause, select the earlier task, start) leave
 *     the earlier task running again, with the database agreeing — the case that used to expire with nobody counting.
 *  4. All of it works with NO screen: nothing here creates an activity.
 *
 * Run with: ./gradlew :capabilities:task-list-screen:connectedDebugAndroidTest
 */
@RunWith(AndroidJUnit4::class)
class TimerOwnerRequestsTest {

    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext

    private lateinit var db: TaskDatabase
    private lateinit var repository: TaskRepository
    private lateinit var bus: EventBus
    private lateinit var host: TimerOwnerHost

    private lateinit var taskA: Task
    private lateinit var taskB: Task
    private lateinit var intA: Task

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(context, TaskDatabase::class.java).allowMainThreadQueries().build()
        bus = EventBus(Supervisor())
        repository = TaskRepository(
            dao = db.taskDao(),
            runLog = RunLogRepository(db.runLogDao(), context, SystemClock()),
            interruptReturnDao = db.interruptReturnDao(),
            loadFactorDao = db.taskLoadFactorDao(),
            taskLinkDao = db.taskLinkDao(),
            taskMembershipDao = db.taskMembershipDao(),
            membershipAclDao = db.membershipAclDao(),
            bus = bus,
            news = TaskNews(CoreRouter(Supervisor(), BusLog())),   // nobody listens here
            clock = SystemClock(),
        )
        val prefs = context.getSharedPreferences("timer_owner_test_prefs", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
        val noAlarm = object : AlarmRingingQuery {
            override fun ringingAlarm(): RingingAlarm? = null
        }
        host = TimerOwnerHost(
            application = context.applicationContext as Application,
            prefs = prefs,
            repository = repository,
            alarmQuery = noAlarm,
            bus = bus,
            clock = SystemClock(),
            wakeDao = db.taskWakeDao(),
            net = CoreRouter(Supervisor(), BusLog()),   // open rules: no alarm-ringer here, so alarm commands find no route
        )
        host.start()

        taskA = seed("task-a")
        taskB = seed("task-b")
        intA  = seed("int-a-task")
        runBlocking { repository.setInterruptTask(intA, slot = "A") }

        host.viewModel   // build the owner now; requests wait for its start-up recovery anyway
    }

    @After
    fun tearDown() {
        db.close()
    }

    // ── select ────────────────────────────────────────────────────────────────

    @Test
    fun selectById_seatsThatTask_withoutStartingIt() {
        select(TaskSelectRequest(taskId = taskA.id))
        val state = ask()
        assertEquals(taskA.id, state.taskId)
        assertFalse(state.running)
        assertNull(state.interruptSlot)
    }

    @Test
    fun selectBySlot_seatsTheIntTask_withoutStartingIt() {
        select(TaskSelectRequest(interruptSlot = "A"))
        val state = ask()
        assertEquals(intA.id, state.taskId)
        assertEquals("A", state.interruptSlot)
        assertFalse("selecting must never start a timer", state.running)
    }

    @Test
    fun selectBySlot_nobodyHolds_changesNothing() {
        select(TaskSelectRequest(taskId = taskA.id))
        select(TaskSelectRequest(interruptSlot = "B"))
        assertEquals(taskA.id, ask().taskId)
    }

    @Test
    fun selectNone_closesTheCard() {
        select(TaskSelectRequest(interruptSlot = "A"))
        select(TaskSelectRequest(none = true))
        assertNull(ask().taskId)
    }

    // ── start / pause / state ─────────────────────────────────────────────────

    @Test
    fun start_runsTheCurrentTask_andPauseStopsIt() {
        select(TaskSelectRequest(taskId = taskA.id))
        publish(Topics.TIMER_START_REQUESTED)
        assertTrue(ask().running)
        waitUntil("db shows task-a running") { runBlocking { repository.getTaskById(taskA.id)!!.isRunning } }

        publish(Topics.TIMER_PAUSE_REQUESTED)
        assertFalse(ask().running)
        waitUntil("db shows task-a paused") { runBlocking { !repository.getTaskById(taskA.id)!!.isRunning } }
    }

    @Test
    fun start_withNothingSelected_doesNothing() {
        publish(Topics.TIMER_START_REQUESTED)
        val state = ask()
        assertNull(state.taskId)
        assertFalse(state.running)
    }

    @Test
    fun state_isAnsweredWithNoScreen() {
        // Nothing in this test creates an activity: the owner answers because the process-wide host does.
        assertNull(ask().taskId)
    }

    // ── a whole phone call, as the call handler asks for it ───────────────────

    @Test
    fun aPhoneCall_pausesTheRunningTask_runsTheCallTask_thenGivesTheTaskBack() {
        select(TaskSelectRequest(taskId = taskB.id))
        publish(Topics.TIMER_START_REQUESTED)
        assertTrue(ask().running)

        // call started: select the INT slot, check it took, start it
        select(TaskSelectRequest(interruptSlot = "A", message = "Call started → {task}"))
        assertEquals(intA.id, ask().taskId)
        publish(Topics.TIMER_START_REQUESTED)
        val inCall = ask()
        assertEquals(intA.id, inCall.taskId)
        assertTrue(inCall.running)
        waitUntil("task-b paused in the database") { runBlocking { !repository.getTaskById(taskB.id)!!.isRunning } }
        waitUntil("int-a running in the database") { runBlocking { repository.getTaskById(intA.id)!!.isRunning } }

        // call ended: pause the call task, select the earlier task, start it again
        publish(Topics.TIMER_PAUSE_REQUESTED)
        select(TaskSelectRequest(taskId = taskB.id, message = "Call ended → {task}"))
        assertEquals(taskB.id, ask().taskId)
        publish(Topics.TIMER_START_REQUESTED)
        val after = ask()
        assertEquals(taskB.id, after.taskId)
        assertTrue(after.running)
        waitUntil("task-b running again in the database") { runBlocking { repository.getTaskById(taskB.id)!!.isRunning } }
        waitUntil("int-a paused in the database") { runBlocking { !repository.getTaskById(intA.id)!!.isRunning } }
    }

    // ── helpers ───────────────────────────────────────────────────────────────

    private fun seed(name: String): Task = runBlocking {
        val t = Task(name = name, priority = 4, timeSliceSeconds = 600L)
        repository.insert(t)
        repository.getTaskById(t.id)!!
    }

    private fun select(request: TaskSelectRequest) = runBlocking {
        bus.publish(Topics.TASK_SELECT_REQUESTED, request, "test")
    }

    private fun publish(topic: com.eevdf.kernel.eventbus.Topic<Unit>) = runBlocking {
        bus.publish(topic, Unit, "test")
    }

    private fun ask(): TimerStateSnapshot = runBlocking {
        bus.request(Topics.TIMER_STATE_REQUESTED, Unit, "test") ?: error("the timer owner did not answer")
    }

    /** Polls (the database write behind a timer change is asynchronous) until [condition] holds or fails. */
    private fun waitUntil(what: String, timeoutMs: Long = 5_000L, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (condition()) return
            Thread.sleep(25)
        }
        fail("Timed out after ${timeoutMs}ms waiting for: $what")
    }
}
