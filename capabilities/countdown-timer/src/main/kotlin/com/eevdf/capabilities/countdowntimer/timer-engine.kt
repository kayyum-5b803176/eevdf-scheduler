package com.eevdf.capabilities.countdowntimer

import android.os.CountDownTimer
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import com.eevdf.capabilities.runhistory.RunSession
import com.eevdf.capabilities.taskstorage.Task
import com.eevdf.capabilities.taskstorage.TaskTimerState
import com.eevdf.capabilities.taskstorage.timerState
import com.eevdf.capabilities.taskstorage.withTimerState
import com.eevdf.kernel.clock.Clock
import com.eevdf.kernel.clock.SystemClock
import com.eevdf.kernel.eventbus.EventBus
import com.eevdf.kernel.eventbus.Topics
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Owns ALL running-timer mechanics for one active task.
 *
 * ── Responsibilities ──────────────────────────────────────────────────────────
 *  • Manage the single CountDownTimer that wakes the UI every second.
 *  • Re-derive remaining from epoch on every tick — CountDownTimer's internal
 *    millisUntilFinished is NEVER used for display values.
 *  • Emit [tickSeconds] for the UI countdown label / progress bar.
 *  • Emit [expiredTask] + [expiredSession] exactly once when the slice hits zero.
 *    [expiredSession] carries the real wall-clock start epoch so the ViewModel
 *    can credit the ACTUAL elapsed time (remaining slice), never timeSliceSeconds.
 *
 * ── Non-responsibilities (ViewModel's job) ────────────────────────────────────
 *  • Database writes.
 *  • EEVDF vruntime / virtualDeadline updates.
 *  • Notifications, AlarmManager, sound, vibration.
 *  • Delay / wait phases (NOTIFICATION task type).
 *
 * ── Idempotency ───────────────────────────────────────────────────────────────
 *  start()  on the same running task id → no-op.
 *  pause()  when not running            → returns null.
 *  reset()  when already idle           → returns null.
 *  clear()  always safe.
 */
class TimerEngine(
    /**
     * Optional so existing/test construction (`TimerEngine()`) keeps working
     * unchanged. When supplied, this engine publishes `Topics.TIMER_EXPIRED`
     * on every genuine expiry (see [attachTicker]'s `onFinish` and
     * [restoreFromDb]) — the one real publish site for the topic this
     * capability's manifest.kt declares. It is deliberately UNCONDITIONAL,
     * unlike the `alarm-ringer/ring-expire` command (published by
     * task-list-screen's `TimerLifecycleDelegate`, and skipped for
     * NOTIFICATION-type tasks) — so `TIMER_EXPIRED` is the one signal that
     * fires for every task type's slice hitting zero, regardless of what
     * happens next.
     */
    private val bus: EventBus? = null,
    /**
     * The single source of "now" for this engine — defaults to the real
     * clock, but a test can inject [com.eevdf.kernel.clock.FixedClock] to
     * make expiry/pause/resume timing fully deterministic (kernel rule 1).
     */
    private val clock: Clock = SystemClock(),
) {

    /**
     * Backs [bus]-published events. Lives as long as this engine instance
     * (itself owned for the lifetime of the ViewModel that constructs it,
     * same as `TimerEngine` overall) — `onFinish`/`restoreFromDb` are not
     * `suspend` (CountDownTimer callbacks, a plain method call from
     * ViewModel.init), so publishing needs its own scope rather than the
     * caller's. Deliberately not tied to [clear] below: `clear()` is a
     * routine reset called many times over this engine's life (pause,
     * task-switch), not a one-time teardown — cancelling this scope there
     * would silently kill every publish after the very first reset.
     */
    private val publishScope = CoroutineScope(Dispatchers.Main.immediate + SupervisorJob())

    // ── Output LiveData ───────────────────────────────────────────────────────

    /**
     * Emits remaining seconds on every 1-second tick.
     * Always derived from [TaskTimerState.remainingSecs] — never from
     * CountDownTimer.millisUntilFinished, so immune to CountDownTimer drift.
     */
    private val _tickSeconds   = MutableLiveData<Long>()
    val tickSeconds: LiveData<Long> = _tickSeconds

    /**
     * Fires once with the updated Task (state = Expired, remainingSeconds = 0)
     * when the slice reaches zero.
     */
    private val _expiredTask   = MutableLiveData<Task>()
    val expiredTask: LiveData<Task> = _expiredTask

    /**
     * Fires alongside [expiredTask] with a [RunSession] whose startEpochMs is
     * the real wall-clock epoch when Start was last tapped — NOT derived from
     * timeSliceSeconds.  The ViewModel MUST use this to credit vruntime so that
     * only the remaining slice (e.g. 3s of a 10s task paused at 7s) is charged,
     * never the full slice.
     *
     * Also emitted by [restoreFromDb] as a [RunSession.Recovered] when the timer
     * expired while the app was dead.
     */
    private val _expiredSession = MutableLiveData<RunSession>()
    val expiredSession: LiveData<RunSession> = _expiredSession

    // ── Internal state ────────────────────────────────────────────────────────

    private var countDownTimer: CountDownTimer? = null
    private var activeTask:     Task?           = null
    private var inMemoryState:  TaskTimerState      = TaskTimerState.Idle

    /** Epoch ms the CURRENT run began (the last start / resume); 0 while nothing is running. */
    val runStartEpochMs: Long
        get() = (inMemoryState as? TaskTimerState.Running)?.startTimeEpoch ?: 0L

    /**
     * The session for the most recent expiry, captured synchronously the instant
     * the slice hits zero (in onFinish / restoreFromDb) BEFORE expiredTask is
     * posted. The ViewModel reads it via [consumeExpiredSession] in its
     * expiredTask observer, so vruntime crediting no longer depends on the
     * delivery order of two separate LiveData posts (the old race that caused
     * run accounting — vruntime/totalRunTime — to be silently dropped).
     */
    @Volatile private var pendingExpiredSession: RunSession? = null

    /** Atomically read and clear the pending expiry session. */
    fun consumeExpiredSession(): RunSession? {
        val s = pendingExpiredSession
        pendingExpiredSession = null
        return s
    }

    // ── Public API ────────────────────────────────────────────────────────────

    /**
     * Start or resume the engine for [task].
     * [task] must already have correct epoch columns written by
     * task.withTimerState(TaskTimerState.resume(…)) before this call.
     * Idempotent: same task id already running → no-op.
     */
    fun start(task: Task) {
        if (activeTask?.id == task.id && inMemoryState is TaskTimerState.Running) return

        val state   = task.timerState
        val running = if (state is TaskTimerState.Running) state
                      else TaskTimerState.resume(state, clock.nowEpochMillis())

        inMemoryState = running
        activeTask    = task

        val remaining = TaskTimerState.remainingMs(running, task.timeSliceSeconds * 1000L, clock.nowEpochMillis())
        attachTicker(task, remaining)
    }

    /**
     * Pause and return a [Pair] of (updated Task, [RunSession.Paused]) so the
     * ViewModel can credit exactly the seconds consumed this session — derived
     * from real wall-clock timestamps, never from timeSliceSeconds.
     *
     * Returns null if no timer is active.
     */
    fun pause(nowMs: Long = clock.nowEpochMillis()): Pair<Task, RunSession.Paused>? {
        val task = activeTask ?: return null

        // Capture start epoch BEFORE transitioning state — inMemoryState is still Running.
        val sessionStartMs = (inMemoryState as? TaskTimerState.Running)?.startTimeEpoch ?: nowMs

        stopTicker()
        val paused    = TaskTimerState.pause(inMemoryState, nowMs)
        inMemoryState = paused
        val updated   = task.withTimerState(paused, nowMs)
        activeTask    = updated

        val session = RunSession.Paused(
            taskId       = task.id,
            startEpochMs = sessionStartMs,
            endEpochMs   = nowMs
        )
        return Pair(updated, session)
    }

    /**
     * Reset to Idle and return the updated Task (caller persists to DB).
     * Returns null if no task is loaded.
     */
    fun reset(): Task? {
        val task = activeTask ?: return null
        stopTicker()
        inMemoryState = TaskTimerState.Idle
        val updated   = task.withTimerState(TaskTimerState.Idle, clock.nowEpochMillis())
        activeTask    = updated
        return updated
    }

    /**
     * Restore engine after an app kill.
     * Call from ViewModel.init() when DB shows isRunning=1.
     * Re-attaches ticker if time remains; posts to [expiredTask] + [expiredSession]
     * if already elapsed.  Does NOT reschedule AlarmManager — the foreground service
     * already did that.
     */
    fun restoreFromDb(task: Task) {
        val state = task.timerState
        if (state !is TaskTimerState.Running) return

        inMemoryState = state
        activeTask    = task

        val sliceMs   = task.timeSliceSeconds * 1000L
        val nowMs     = clock.nowEpochMillis()
        val remaining = TaskTimerState.remainingMs(state, sliceMs, nowMs)

        if (remaining > 0L) {
            attachTicker(task, remaining)
        } else {
            // Timer expired while the app was dead.
            // expiryEpoch = when the slice actually ran out (not necessarily now).
            val expiryEpochMs = state.startTimeEpoch + sliceMs - state.accumulatedMs
            val expired       = task.withTimerState(TaskTimerState.expire(sliceMs), nowMs)
            inMemoryState     = TaskTimerState.expire(sliceMs)

            // Recovered session: credits only the final session's real elapsed time.
            // wallClockSeconds = (expiryEpoch - startEpoch) / 1000 = remaining slice,
            // which may be much less than timeSliceSeconds if the task was paused before.
            val session = RunSession.Recovered(
                taskId       = task.id,
                startEpochMs = state.startTimeEpoch,
                endEpochMs   = expiryEpochMs
            )
            pendingExpiredSession = session
            _expiredSession.postValue(session)
            _expiredTask.postValue(expired)
            bus?.let { b -> publishScope.launch { b.publish(Topics.TIMER_EXPIRED, task.id, "countdown-timer") } }
        }
    }

    /** Snapshot of current in-memory state (ViewModel reads on pause for vruntime). */
    fun currentState(): TaskTimerState = inMemoryState

    /** Hard-stop everything. Idempotent. */
    fun clear() {
        stopTicker()
        activeTask    = null
        inMemoryState = TaskTimerState.Idle
    }

    // ── Internal ──────────────────────────────────────────────────────────────

    private fun attachTicker(task: Task, remainingMs: Long) {
        stopTicker()
        val sliceSecs = task.timeSliceSeconds

        countDownTimer = object : CountDownTimer(remainingMs, 1000L) {
            override fun onTick(millisUntilFinished: Long) {
                // Re-derive from epoch every tick — intentionally ignoring
                // CountDownTimer's own millisUntilFinished to avoid drift.
                val secs = TaskTimerState.remainingSecs(inMemoryState, sliceSecs, clock.nowEpochMillis())
                _tickSeconds.postValue(secs)
            }
            override fun onFinish() {
                stopTicker()
                val endMs      = clock.nowEpochMillis()
                val sliceMs    = sliceSecs * 1000L

                // Capture start epoch BEFORE overwriting inMemoryState.
                // inMemoryState is still Running here — this is the last moment
                // startTimeEpoch is available.  After expire() it is gone.
                val sessionStartMs = (inMemoryState as? TaskTimerState.Running)
                    ?.startTimeEpoch ?: endMs

                val expired = TaskTimerState.expire(sliceMs)
                inMemoryState = expired

                // session.wallClockSeconds = (endMs - sessionStartMs) / 1000
                // = actual remaining slice, NOT timeSliceSeconds.
                val session = RunSession.Expired(
                    taskId       = task.id,
                    startEpochMs = sessionStartMs,
                    endEpochMs   = endMs
                )
                pendingExpiredSession = session   // set BEFORE posting expiredTask (no race)
                _expiredSession.postValue(session)
                _expiredTask.postValue(task.withTimerState(expired, endMs))
                bus?.let { b -> publishScope.launch { b.publish(Topics.TIMER_EXPIRED, task.id, "countdown-timer") } }
            }
        }.start()
    }

    private fun stopTicker() {
        countDownTimer?.cancel()
        countDownTimer = null
    }
}
