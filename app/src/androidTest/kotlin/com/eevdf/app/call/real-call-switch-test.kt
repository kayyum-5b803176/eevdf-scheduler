package com.eevdf.app.call

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.telephony.TelephonyManager
import android.util.Log
import android.widget.Toast
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.eevdf.capabilities.runhistory.RunLogRepository
import com.eevdf.capabilities.settingsstorage.contract.AutoSwitchPrefs
import com.eevdf.capabilities.taskstorage.Task
import com.eevdf.capabilities.taskstorage.TaskDatabase
import com.eevdf.capabilities.taskstorage.TaskNews
import com.eevdf.capabilities.taskstorage.TaskRepository
import com.eevdf.capabilities.taskstorage.TaskTimerState
import com.eevdf.capabilities.taskstorage.timerState
import com.eevdf.capabilities.taskstorage.withTimerState
import com.eevdf.kernel.clock.SystemClock
import com.eevdf.kernel.eventbus.EventBus
import com.eevdf.kernel.eventbus.BusLog
import com.eevdf.kernel.network.CoreRouter
import com.eevdf.kernel.supervisor.Supervisor
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * SEMI-AUTOMATIC test of the call auto-switch on a REAL device with a REAL call.
 *
 * The test sets everything up, then waits for YOU to phone this device from another phone:
 *
 *   1. task-a (a seeded task) is running, INT-A is assigned to another seeded task.
 *   2. You call this phone. The system's PHONE_STATE broadcast reaches the real
 *      CallStateReceiver → CallSwitchHandler → requests over the bus → the timer owner (nothing is faked). The test checks the
 *      database: INT-A is now running and task-a is paused.
 *   3. You hang up. The test checks: INT-A is paused and task-a is running again.
 *
 * It runs inside the DEBUG app (`com.eevdf.scheduler.debug`), so it uses the debug app's data —
 * never the release app's. It tidies up after itself (deletes its tasks, restores the call
 * settings and the previous INT-A).
 *
 * OFF by default, because it blocks until a human calls. Turn it on with the instrumentation
 * argument `realCall=true`:
 *   • Android Studio: Run ▸ Edit Configurations ▸ this test ▸ "Instrumentation extra params"
 *     ▸ add name `realCall`, value `true`.
 *   • Gradle: ./gradlew :app:connectedDebugAndroidTest \
 *       -Pandroid.testInstrumentationRunnerArguments.class=com.eevdf.app.call.RealCallSwitchTest \
 *       -Pandroid.testInstrumentationRunnerArguments.realCall=true
 * Optional: `callTestWaitSeconds` (default 120) — how long to wait for the call, and again for the hang-up.
 *
 * Prompts appear in Logcat (filter by tag CALL_TEST) and as a toast on the phone's screen.
 *
 * Limits: the app PROCESS is alive during the test (it hosts the test), so this does not cover a
 * call arriving while the process is dead. Needs the Phone permission (READ_PHONE_STATE); the test
 * tries to grant it itself with `pm grant`.
 */
@RunWith(AndroidJUnit4::class)
class RealCallSwitchTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context: Context = instrumentation.targetContext
    private val mainHandler = Handler(Looper.getMainLooper())

    private lateinit var repository: TaskRepository
    private var taskAId: String? = null
    private var intAId: String? = null
    private var previousIntA: Task? = null
    private var savedPrefs: SavedPrefs? = null

    private data class SavedPrefs(
        val detection: Boolean,
        val slot: String?,
        val quickSwitch: Boolean,
        val bubble: Boolean,
        val lastCallState: String?,
    )

    // ── set-up / tear-down ────────────────────────────────────────────────────

    @Before
    fun setUp() {
        assumeTrue(
            "Real-call test is OFF by default (it waits for a human to phone this device). " +
                "Enable it with the instrumentation argument realCall=true — see the class KDoc.",
            InstrumentationRegistry.getArguments().getString("realCall") == "true",
        )

        val db = TaskDatabase.getDatabase(context)   // the SAME singleton the app's Hilt graph uses
        repository = TaskRepository(
            dao = db.taskDao(),
            runLog = RunLogRepository(db.runLogDao(), context, SystemClock()),
            interruptReturnDao = db.interruptReturnDao(),
            loadFactorDao = db.taskLoadFactorDao(),
            taskLinkDao = db.taskLinkDao(),
            taskMembershipDao = db.taskMembershipDao(),
            membershipAclDao = db.membershipAclDao(),
            bus = EventBus(Supervisor()),
            news = TaskNews(CoreRouter(Supervisor(), BusLog())),   // nobody listens here
            clock = SystemClock(),
        )

        ensurePhonePermission()

        // Remember, then set, the call settings the receiver and service read.
        savedPrefs = SavedPrefs(
            detection     = AutoSwitchPrefs.isCallDetectionEnabled(context),
            slot          = AutoSwitchPrefs.getCallSlot(context),
            quickSwitch   = AutoSwitchPrefs.isQuickSwitchEnabled(context),
            bubble        = AutoSwitchPrefs.isBubbleEnabled(context),
            lastCallState = AutoSwitchPrefs.getLastCallState(context),
        )
        AutoSwitchPrefs.setCallDetectionEnabled(context, true)
        AutoSwitchPrefs.setCallSlot(context, "A")
        AutoSwitchPrefs.setQuickSwitchEnabled(context, true)   // no longer needed for the switch (6.68.0); kept so the settings match a real phone
        AutoSwitchPrefs.setBubbleEnabled(context, false)       // no overlay permission needed
        // The receiver only acts on an IDLE → RINGING/OFFHOOK transition.
        AutoSwitchPrefs.saveLastCallState(context, TelephonyManager.EXTRA_STATE_IDLE)

        runBlocking {
            // The debug app's data is disposable, but never leave two timers running.
            val now = System.currentTimeMillis()
            repository.getRunningTask()?.let { other ->
                repository.update(other.withTimerState(TaskTimerState.pause(other.timerState, now), now))
            }
            previousIntA = repository.getInterruptTaskBySlot("A")

            val taskA = seed("CALLTEST task-a")
            val intA  = seed("CALLTEST int-a")
            taskAId = taskA.id
            intAId  = intA.id
            repository.setInterruptTask(intA, slot = "A")

            // task-a is the running task when the call arrives.
            val fresh = repository.getTaskById(taskA.id)!!
            repository.update(fresh.withTimerState(TaskTimerState.resume(fresh.timerState, now), now))

            check(repository.getRunningTask()?.id == taskA.id) { "set-up: task-a should be the only running task" }
            check(repository.getInterruptTaskBySlot("A")?.id == intA.id) { "set-up: INT-A should be assigned" }
        }
    }

    @After
    fun tearDown() {
        if (!::repository.isInitialized) return   // the test was skipped before set-up
        runBlocking {
            listOfNotNull(taskAId, intAId).forEach { id ->
                repository.getTaskById(id)?.let { repository.delete(it) }
            }
            previousIntA?.let { prev ->
                repository.getTaskById(prev.id)?.let { repository.setInterruptTask(it, slot = "A") }
            }
        }
        savedPrefs?.let { p ->
            AutoSwitchPrefs.setCallDetectionEnabled(context, p.detection)
            if (p.slot != null) AutoSwitchPrefs.setCallSlot(context, p.slot) else AutoSwitchPrefs.clearCallSlot(context)
            AutoSwitchPrefs.setQuickSwitchEnabled(context, p.quickSwitch)
            AutoSwitchPrefs.setBubbleEnabled(context, p.bubble)
            p.lastCallState?.let { AutoSwitchPrefs.saveLastCallState(context, it) }
        }
    }

    // ── the test ──────────────────────────────────────────────────────────────

    @Test
    fun realCall_switchesToIntA_thenBackToTheRunningTask() {
        val waitSeconds = InstrumentationRegistry.getArguments()
            .getString("callTestWaitSeconds")?.toLongOrNull() ?: 120L
        val remainingBefore = fetch(taskAId!!).remainingSeconds

        // ── phase 1: the call arrives ─────────────────────────────────────────
        val switched = waitFor(
            seconds = waitSeconds,
            reminder = "CALL THIS PHONE NOW from your other phone, and let it ring.",
        ) { fetch(intAId!!).isRunning }
        if (!switched) {
            fail(diagnostics("INT-A never started running within ${waitSeconds}s of waiting for a call."))
        }
        val taskAAfterCall = fetch(taskAId!!)
        assertFalse("task-a must be paused while the call is on", taskAAfterCall.isRunning)
        assertTrue(
            "task-a's remaining time must not have increased",
            taskAAfterCall.remainingSeconds <= remainingBefore,
        )

        // ── phase 2: the call ends ────────────────────────────────────────────
        val restored = waitFor(
            seconds = waitSeconds,
            reminder = "Call switched to INT-A. Now HANG UP.",
        ) { fetch(taskAId!!).isRunning && !fetch(intAId!!).isRunning }
        if (!restored) {
            fail(diagnostics("After hanging up, task-a did not resume and INT-A did not pause within ${waitSeconds}s."))
        }
    }

    // ── helpers ───────────────────────────────────────────────────────────────

    private suspend fun seed(name: String): Task {
        val t = Task(name = name, priority = 4, timeSliceSeconds = 3_600L)
        repository.insert(t)
        return repository.getTaskById(t.id)!!
    }

    private fun fetch(id: String): Task = runBlocking { repository.getTaskById(id)!! }

    /** Polls until [condition] holds (true) or [seconds] pass (false), repeating [reminder] every 10 s. */
    private fun waitFor(seconds: Long, reminder: String, condition: () -> Boolean): Boolean {
        val deadline = System.currentTimeMillis() + seconds * 1_000L
        var nextReminder = 0L
        while (System.currentTimeMillis() < deadline) {
            if (condition()) return true
            val now = System.currentTimeMillis()
            if (now >= nextReminder) {
                prompt("$reminder (waiting up to ${seconds}s)")
                nextReminder = now + 10_000L
            }
            Thread.sleep(250)
        }
        return condition()
    }

    private fun prompt(message: String) {
        Log.w(TAG, message)
        mainHandler.post { Toast.makeText(context, message, Toast.LENGTH_LONG).show() }
    }

    private fun ensurePhonePermission() {
        fun granted() = context.checkSelfPermission(Manifest.permission.READ_PHONE_STATE) ==
            PackageManager.PERMISSION_GRANTED
        if (granted()) return
        val pfd = instrumentation.uiAutomation.executeShellCommand(
            "pm grant ${context.packageName} ${Manifest.permission.READ_PHONE_STATE}",
        )
        // Reading the output waits for the command to finish; it also says WHY a refused grant was refused.
        val output = ParcelFileDescriptor.AutoCloseInputStream(pfd).use { String(it.readBytes()).trim() }
        val end = System.currentTimeMillis() + 3_000L
        while (!granted() && System.currentTimeMillis() < end) Thread.sleep(100)
        check(granted()) {
            "READ_PHONE_STATE is not granted to ${context.packageName}, and `pm grant` did not fix it " +
                "(its output: '${output.ifEmpty { "none" }}'). Install with `-g` (app/build.gradle.kts " +
                "installation { installOptions(\"-g\") }), or grant the Phone permission in " +
                "Settings ▸ Apps ▸ (debug app) ▸ Permissions, then run the test again."
        }
    }

    /** What to look at when the switch did not happen: tells "broadcast never arrived" from "arrived but no switch". */
    private fun diagnostics(headline: String): String {
        val lastState = AutoSwitchPrefs.getLastCallState(context)
        val hint = when (lastState) {
            TelephonyManager.EXTRA_STATE_IDLE, null ->
                "The receiver never saw the call (last call state is still IDLE): the system broadcast did not " +
                    "arrive. Check the Phone permission and the phone's battery / auto-start restrictions for the debug app."
            else ->
                "The receiver DID see the call (last call state = $lastState) but the switch did not happen: " +
                    "look at CallSwitchHandler and the timer owner (TimerOwnerHost) in Logcat, and the bus log: timer.state-requested, scheduler.task-select-requested."
        }
        return "$headline\n$hint\n" +
            "detection=${AutoSwitchPrefs.isCallDetectionEnabled(context)} " +
            "slot=${AutoSwitchPrefs.getCallSlot(context)} " +
            "quickSwitch=${AutoSwitchPrefs.isQuickSwitchEnabled(context)} " +
            "lastCallState=$lastState"
    }

    private companion object { const val TAG = "CALL_TEST" }
}
