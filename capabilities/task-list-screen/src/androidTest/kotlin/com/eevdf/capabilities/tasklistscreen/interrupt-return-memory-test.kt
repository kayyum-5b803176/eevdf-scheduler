package com.eevdf.capabilities.tasklistscreen

import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import androidx.lifecycle.Observer
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.eevdf.capabilities.runhistory.RunLogRepository
import com.eevdf.capabilities.taskstorage.InterruptReturnEntry
import com.eevdf.capabilities.taskstorage.Task
import com.eevdf.capabilities.taskstorage.TaskDatabase
import com.eevdf.capabilities.taskstorage.TaskNews
import com.eevdf.capabilities.taskstorage.TaskRepository
import com.eevdf.kernel.clock.SystemClock
import com.eevdf.kernel.contracts.AlarmRingingQuery
import com.eevdf.kernel.contracts.RingingAlarm
import com.eevdf.kernel.eventbus.BusLog
import com.eevdf.kernel.eventbus.EventBus
import com.eevdf.kernel.network.CoreRouter
import com.eevdf.kernel.supervisor.Supervisor
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 6.66.2 — INT-A / INT-B return-to memory, tested through the REAL [TaskViewModel] and
 * [InterruptDelegate] on an in-memory Room database (so every save / clear / lookup goes
 * through the real repository code). Nothing is faked except the alarm query.
 *
 * What these lock in:
 *  1. Each slot owns its own memory; switching INT-A ↔ INT-B never copies or clears it.
 *  2. An INT tap never closes the card (nothing saved → toast, card stays).
 *  3. A remembered task that is hidden (sleeping / completed) is NOT returned to, the memory
 *     is KEPT, and a toast says why; it works again once the task is visible.
 *  4. Deleting the remembered task clears the memory.
 *  5. Tapping INT on an empty card leaves the memory alone; after an expiry it remembers the
 *     expired task.
 *  6. The memory survives a "reboot" (a brand-new ViewModel on the same database).
 *
 * Not covered: a task WAITING for a group-semaphore slot (needs a semaphore group set-up) —
 * it takes the same "not in the visible pool" path as sleeping, which IS covered.
 *
 * Run with: ./gradlew :capabilities:task-list-screen:connectedDebugAndroidTest
 *           (needs a device or emulator; runs in the test APK, never touches the app's data).
 */
@RunWith(AndroidJUnit4::class)
class InterruptReturnMemoryTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context: Context = instrumentation.targetContext

    private lateinit var db: TaskDatabase
    private lateinit var repository: TaskRepository
    private lateinit var bus: EventBus
    private lateinit var vm: TaskViewModel

    private lateinit var taskA: Task
    private lateinit var intA: Task
    private lateinit var intB: Task

    private val noopPoolObserver = Observer<List<Task>> { }
    private val observedVms = mutableListOf<TaskViewModel>()

    // ── set-up / tear-down ────────────────────────────────────────────────────

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(context, TaskDatabase::class.java)
            .allowMainThreadQueries()
            .build()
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
        vm = newViewModel()

        taskA = seedTask("task-a")
        intA  = seedTask("int-a-task")
        intB  = seedTask("int-b-task")
        // The view model reads INT-A / INT-B from the database when it is made;
        // let those reads finish so a late one cannot land after the assignments below.
        settle()
        assignInterrupt(vm, intA, "A")
        assignInterrupt(vm, intB, "B")
    }

    @After
    fun tearDown() {
        onMain { observedVms.forEach { it.activeTasks.removeObserver(noopPoolObserver) } }
        db.close()
    }

    // ── 1. the reported repro ─────────────────────────────────────────────────

    /** task-a → tap INT-A → switch to INT-B → tap INT-B → tap INT-B again: the card must stay open. */
    @Test
    fun reportedRepro_tapIntBTwice_cardStaysOpen_andNothingIsCopiedOrCleared() {
        seatOnCard(vm, taskA)

        tapIntA(vm)
        waitUntil("card shows INT-A") { cardId(vm) == intA.id }
        waitUntil("INT-A remembers task-a") { memory("A") == taskA.id }

        onMain { vm.toggleInterruptSlot() }
        tapIntB(vm)
        waitUntil("card shows INT-B") { cardId(vm) == intB.id }
        settle()
        // Switching A → B must not copy task-a into B, and must not touch A's memory.
        assertNull("INT-B must not inherit task-a", memory("B"))
        assertEquals("INT-A memory must be untouched", taskA.id, memory("A"))

        tapIntB(vm)   // used to CLOSE the card
        waitUntil("toast says nothing is saved") { toast(vm)?.contains("no saved task") == true }
        assertEquals("card must stay on INT-B", intB.id, cardId(vm))
        assertEquals("INT-A memory still untouched", taskA.id, memory("A"))
        assertNull(memory("B"))

        // And INT-A still returns to task-a afterwards.
        tapIntA(vm)
        waitUntil("card shows INT-A") { cardId(vm) == intA.id }
        tapIntA(vm)
        waitUntil("returned to task-a") { cardId(vm) == taskA.id }
    }

    // ── 2. basic return + consume ─────────────────────────────────────────────

    @Test
    fun intBack_returnsToSavedTask_andConsumesTheMemory() {
        seatOnCard(vm, taskA)
        tapIntA(vm)
        waitUntil("card shows INT-A") { cardId(vm) == intA.id }
        waitUntil("memory saved") { memory("A") == taskA.id }

        tapIntA(vm)
        waitUntil("returned to task-a") { cardId(vm) == taskA.id }
        waitUntil("memory consumed") { memory("A") == null }
    }

    // ── 3. hidden tasks ───────────────────────────────────────────────────────

    @Test
    fun sleepingTask_isNotReturnedTo_memoryKept_andWorksAgainWhenAwake() {
        seatOnCard(vm, taskA)
        tapIntA(vm)
        waitUntil("card shows INT-A") { cardId(vm) == intA.id }
        waitUntil("memory saved") { memory("A") == taskA.id }

        setSleep(taskA.id, System.currentTimeMillis() + 3_600_000L)
        waitUntil("task-a left the visible pool") { !inPool(vm, taskA.id) }

        tapIntA(vm)
        waitUntil("toast explains why") { toast(vm)?.contains("sleeping") == true }
        assertEquals("card must stay on INT-A", intA.id, cardId(vm))
        assertEquals("memory must be kept", taskA.id, memory("A"))

        setSleep(taskA.id, 0L)
        waitUntil("task-a is visible again") { inPool(vm, taskA.id) }
        tapIntA(vm)
        waitUntil("returned to task-a") { cardId(vm) == taskA.id }
    }

    @Test
    fun completedTask_isNotReturnedTo_andItsMemoryIsKept() {
        seatOnCard(vm, taskA)
        tapIntA(vm)
        waitUntil("card shows INT-A") { cardId(vm) == intA.id }
        waitUntil("memory saved") { memory("A") == taskA.id }

        runBlocking { repository.markCompleted(repository.getTaskById(taskA.id)!!) }
        waitUntil("task-a left the visible pool") { !inPool(vm, taskA.id) }

        tapIntA(vm)
        waitUntil("toast explains why") { toast(vm)?.contains("completed") == true }
        assertEquals("card must stay on INT-A", intA.id, cardId(vm))
        // markCompleted used to clear this row.
        assertEquals("memory must be kept", taskA.id, memory("A"))
    }

    // ── 4. delete clears ──────────────────────────────────────────────────────

    @Test
    fun deletedTask_clearsTheMemory_andShowsNoSavedTask() {
        seatOnCard(vm, taskA)
        tapIntA(vm)
        waitUntil("card shows INT-A") { cardId(vm) == intA.id }
        waitUntil("memory saved") { memory("A") == taskA.id }

        runBlocking { repository.delete(repository.getTaskById(taskA.id)!!) }
        waitUntil("memory cleared by delete") { memory("A") == null }

        tapIntA(vm)
        waitUntil("toast says nothing saved") { toast(vm)?.contains("no saved task") == true }
        assertEquals("card must stay on INT-A", intA.id, cardId(vm))
    }

    // ── 5. empty card / expiry ────────────────────────────────────────────────

    @Test
    fun tapIntOnAnEmptyCard_leavesTheExistingMemoryAlone() {
        seatOnCard(vm, taskA)
        tapIntA(vm)
        waitUntil("card shows INT-A") { cardId(vm) == intA.id }
        waitUntil("memory saved") { memory("A") == taskA.id }

        onMain { vm.currentTaskOwner.set(null) }          // the card is empty (closed by the user)
        waitUntil("card empty") { cardId(vm) == null }

        tapIntA(vm)                                        // used to save "nothing" = wipe the memory
        waitUntil("card shows INT-A") { cardId(vm) == intA.id }
        settle()
        assertEquals("memory must be untouched", taskA.id, memory("A"))
    }

    @Test
    fun afterAnExpiry_tapIntRemembersTheExpiredTask() {
        // The card is empty because task-a's slice just ended and its alarm is still up.
        onMain {
            vm.taskToRestoreAfterExpire = taskA
            vm._alarmTaskName.value = taskA.name
        }
        tapIntA(vm)
        waitUntil("expired task remembered for INT-A") { memory("A") == taskA.id }
        // (The card itself is not asserted: re-seating the expired task is asynchronous and unchanged.)
    }

    // ── 6. reboot ─────────────────────────────────────────────────────────────

    @Test
    fun memorySurvivesAReboot() {
        seatOnCard(vm, taskA)
        tapIntA(vm)
        waitUntil("card shows INT-A") { cardId(vm) == intA.id }
        waitUntil("memory saved") { memory("A") == taskA.id }

        // "Reboot": a brand-new ViewModel on the same database — its in-memory cache is empty.
        val vm2 = newViewModel()
        assignInterrupt(vm2, intA, "A")
        seatOnCard(vm2, intA)

        tapIntA(vm2)
        waitUntil("returned to task-a after reboot") { cardId(vm2) == taskA.id }
    }

    // ── helpers ───────────────────────────────────────────────────────────────

    private fun newViewModel(): TaskViewModel {
        val prefs: SharedPreferences =
            context.getSharedPreferences("interrupt_test_prefs", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
        val noAlarm = object : AlarmRingingQuery {
            override fun ringingAlarm(): RingingAlarm? = null
        }
        // ViewModel init uses observeForever / viewModelScope → must run on the main thread.
        val created = onMain {
            TaskViewModel(
                application = context.applicationContext as Application,
                prefs = prefs,
                repository = repository,
                alarmQuery = noAlarm,
                bus = bus,
                clock = SystemClock(),
                wakeDao = db.taskWakeDao(),
                net = CoreRouter(Supervisor(), BusLog()),   // open rules: no alarm-ringer here
            )
        }
        // MediatorLiveData only computes while observed (MainActivity does this in the app).
        onMain { created.activeTasks.observeForever(noopPoolObserver) }
        observedVms += created
        waitUntil("visible pool loaded") { created.activeTasks.value != null }
        return created
    }

    private fun seedTask(name: String): Task = runBlocking {
        val t = Task(name = name, priority = 4, timeSliceSeconds = 600L)
        repository.insert(t)
        repository.getTaskById(t.id)!!
    }

    private fun assignInterrupt(target: TaskViewModel, task: Task, slot: String) {
        onMain {
            if (slot == "A") target.assignInterruptTask(task) else target.assignInterruptTaskB(task)
        }
        waitUntil("INT-$slot assigned") {
            (if (slot == "A") target.interruptTask.value else target.interruptTaskB.value)?.id == task.id
        }
        waitUntil("INT-$slot task in the visible pool") { inPool(target, task.id) }
    }

    private fun seatOnCard(target: TaskViewModel, task: Task) {
        onMain { target.currentTaskOwner.set(task) }
        waitUntil("card shows ${task.name}") { cardId(target) == task.id }
    }

    private fun tapIntA(target: TaskViewModel) = onMain { target.jumpToInterruptA() }
    private fun tapIntB(target: TaskViewModel) = onMain { target.jumpToInterruptB() }

    private fun cardId(target: TaskViewModel): String? = target.currentTask.value?.id
    private fun toast(target: TaskViewModel): String? = target.toastMessage.value
    private fun inPool(target: TaskViewModel, id: String): Boolean =
        target.activeTasks.value?.any { it.id == id } == true

    private fun memory(slot: String): String? = runBlocking {
        repository.getInterruptReturnTaskId(InterruptReturnEntry.TAB_QUEUE, slot)
    }

    private fun setSleep(taskId: String, untilEpoch: Long) = runBlocking {
        repository.update(repository.getTaskById(taskId)!!.copy(sleepUntilEpoch = untilEpoch))
    }

    /** Runs [block] on the main thread and returns its result (rethrows its failure here). */
    private fun <T> onMain(block: () -> T): T {
        var result: T? = null
        var error: Throwable? = null
        instrumentation.runOnMainSync {
            try { result = block() } catch (t: Throwable) { error = t }
        }
        error?.let { throw it }
        @Suppress("UNCHECKED_CAST")
        return result as T
    }

    /** Polls (the work is asynchronous: coroutines + Room) until [condition] holds or fails. */
    private fun waitUntil(what: String, timeoutMs: Long = 5_000L, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (condition()) return
            Thread.sleep(25)
        }
        fail("Timed out after ${timeoutMs}ms waiting for: $what")
    }

    /** Gives in-flight async work time to finish before asserting that something did NOT happen. */
    private fun settle() = Thread.sleep(400)
}
