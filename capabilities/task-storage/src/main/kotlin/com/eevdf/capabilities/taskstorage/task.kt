package com.eevdf.capabilities.taskstorage

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey
import com.eevdf.capabilities.taskscheduling.DeadlineRule
import com.eevdf.capabilities.taskscheduling.Effort
import com.eevdf.capabilities.taskscheduling.Load
import com.eevdf.capabilities.taskscheduling.LoadRule
import com.eevdf.capabilities.taskscheduling.QueueEntry
import com.eevdf.capabilities.taskscheduling.QuotaQuestion
import com.eevdf.capabilities.taskscheduling.QuotaRule
import com.eevdf.capabilities.taskscheduling.SemaphoreRules
import com.eevdf.capabilities.taskscheduling.Usage
import java.util.UUID

@Entity(tableName = "tasks")
data class Task(
    @PrimaryKey
    override val id: String = UUID.randomUUID().toString(),
    val name: String,
    val description: String = "",
    val priority: Int,
    val timeSliceSeconds: Long,
    // true  = value is inherited from the nearest ancestor; repository propagates
    //         parent changes automatically until the user manually overrides it.
    // false = value was manually assigned by the user.
    val timeSliceInherited: Boolean = false,
    /**
     * `kind:id` — what this task IS, like a process table entry: `process:101`,
     * `user:101`, `undefined:104`. See [IdentityRules] for the kinds, the
     * reserved range (1–100) and the smallest-free-number allocation.
     *
     * Generated, never typed. "" means "not assigned yet" and exists only for the
     * instant before [TaskRepository] writes the row (or sync brings one in) —
     * the repository replaces it with a real value. A `var` so [TaskRepository.insert]
     * can stamp the caller's own object, like the semaphore fields.
     */
    @ColumnInfo(defaultValue = "''")
    var identity: String = "",
    val color: Int = 0,

    // cgroup hierarchy
    override val parentId: String? = null,
    val isGroup: Boolean = false,
    var isGroupExpanded: Boolean = true,

    // EEVDF scheduler state
    var vruntime: Double = 0.0,
    var eligibleTime: Double = 0.0,
    var virtualDeadline: Double = 0.0,
    var lag: Double = 0.0,

    // Timer state
    var remainingSeconds: Long = timeSliceSeconds,
    var isRunning: Boolean = false,
    override var isCompleted: Boolean = false,
    var totalRunTime: Long = 0L,
    var runCount: Int = 0,

    val isInterrupt: Boolean = false,

    /**
     * Which interrupt slot this task occupies when [isInterrupt] is true.
     * "A" = INT-A slot (legacy default), "B" = INT-B slot.
     * Ignored when [isInterrupt] is false.
     */
    val interruptSlot: String = "A",

    // Task type — drives which sound/vibration profile fires on expiry
    // Values: "DEFAULT" | "NOTIFICATION" | "ALARM" | "CUSTOM"
    val taskType: String = "DEFAULT",

    // Notice type only: seconds to wait before the countdown starts (0–300)
    val notificationDelaySeconds: Long = 0L,

    // Notice type only: rest seconds after task timer (0–300), 0 = skip rest
    val notificationRestSeconds: Long = 0L,

    // Notice type only: how many extra cycles (timer→rest) after the first (0 = run once)
    val notificationRepeatCount: Int = 0,

    /**
     * Global: how execute-phase resumes behave after a pause, for any task type.
     *
     *   "MIDDLE"  — resume from the exact second the user paused (default).
     *               e.g. paused at 15 s remaining → resumes at 15 s remaining.
     *
     *   "INITIAL" — resume from the beginning of the current execute phase
     *               (full timeSliceSeconds), regardless of where the pause happened.
     *               e.g. paused at 15 s remaining on execute-2 → resumes with 30 s.
     */
    val resumeType: String = "MIDDLE",

    /**
     * Total elapsed ms accumulated across all sessions before the current one.
     * 0 when Idle. Updated on every Start/Pause so process death loses nothing.
     * READ via Task.timerState — WRITE via Task.withTimerState().
     */
    var accumulatedMs: Long = 0L,

    /**
     * Epoch ms (System.currentTimeMillis) when the timer was last resumed.
     * 0 = paused or never started.
     * liveElapsedMs = accumulatedMs + (now − startTimeEpoch)   // while Running
     * READ via Task.timerState — WRITE via Task.withTimerState().
     */
    var startTimeEpoch: Long = 0L,

    // CPU share pinning — null = auto-float (EEVDF weight-based), 0–100 = fixed %
    val pinnedShare: Double? = null,

    /**
     * Auto-calculated internal scheduling weight derived from [pinnedShare].
     * When non-null, overrides [priority] for all EEVDF weight calculations so
     * that — if the user later removes the pin — the task naturally receives the
     * same CPU share via the float pool.  Null = use [priority] as normal.
     */
    val internalWeight: Double? = null,

    override val createdAt: Long = System.currentTimeMillis(),

    // ── Quota / cgroup CPU bandwidth control ─────────────────────────────────
    //
    // Mirrors Linux's cpu.cfs_quota_us / cpu.cfs_period_us per cgroup.
    //
    // quotaSeconds      — max allowed runtime per period; 0 = unlimited (no quota).
    // quotaPeriodSeconds— length of the rolling window; default 86400 s (1 day).
    // quotaPeriodStart  — epoch ms when the last run ended; 0 = nothing ran yet.
    // quotaUsedSeconds  — seconds used as it was at that moment.
    //
    // The last two are worked out from the runs, by RunAccount only.

    val quotaSeconds: Long = 0L,
    val quotaPeriodSeconds: Long = 86400L,
    var quotaPeriodStartEpoch: Long = 0L,
    var quotaUsedSeconds: Long = 0L,

    // ── Scheduler class override ──────────────────────────────────────────────
    //
    // Mirrors Linux scheduler class hierarchy. Default is "fair_sched_class"
    // which maps to CFS / EEVDF normal scheduling for user tasks.
    //
    // Values (in priority order, highest first):
    //   "stop_sched_class"  — CPU stop/migration/internal kernel control
    //   "dl_sched_class"    — Earliest Deadline First (SCHED_DEADLINE)
    //   "rt_sched_class"    — Fixed-priority realtime (SCHED_FIFO / SCHED_RR)
    //   "fair_sched_class"  — Normal scheduling (CFS / EEVDF) — default
    //   "idle_sched_class"  — Lowest-priority idle tasks (SCHED_IDLE)
    //
    // When "dl_sched_class" is selected, dlRuntimeSeconds / dlDeadlineSeconds /
    // dlPeriodSeconds must be set; they mirror SCHED_DEADLINE's sched_runtime,
    // sched_deadline, and sched_period attributes.

    val schedulerClass: String = "fair_sched_class",

    /**
     * SCHED_DEADLINE — sched_runtime: how long the task may run each period.
     * Only used when [schedulerClass] == "dl_sched_class". 0 = not set.
     */
    val dlRuntimeSeconds: Long = 0L,

    /**
     * SCHED_DEADLINE — sched_deadline: relative deadline from the start of each
     * period within which the task must complete its runtime budget.
     * Only used when [schedulerClass] == "dl_sched_class". 0 = not set.
     */
    val dlDeadlineSeconds: Long = 0L,

    /**
     * SCHED_DEADLINE — sched_period: length of each replenishment period.
     * 0 = use [dlDeadlineSeconds] as the period (Linux default behaviour).
     * Only used when [schedulerClass] == "dl_sched_class".
     */
    val dlPeriodSeconds: Long = 0L,

    // ── SCHED_DEADLINE period accounting ─────────────────────────────────────
    //
    // Mirrors how Linux SCHED_DEADLINE tracks budget per replenishment period.
    //
    // dlPeriodStartEpoch    — epoch ms when the current DL period opened;
    //                         0 = accounting never started (full budget available).
    // dlRuntimeUsedSeconds  — cumulative runtime consumed within the current period.
    //
    // Both are worked out from the runs, by RunAccount only; the person can start
    // a new period (Sync on the edit page).
    // While dlRuntimeUsedSeconds < dlRuntimeSeconds the task holds deadline
    // priority (rank #1 in the Schedule tab).  Once the budget is spent it
    // falls back to normal EEVDF ordering until the next period begins.

    var dlPeriodStartEpoch: Long = 0L,
    var dlRuntimeUsedSeconds: Long = 0L,

    // ── SCHED_FIFO / SCHED_RR — realtime window scheduling ───────────────────
    //
    // Mirrors Linux rt_sched_class.  A task with schedulerClass == "rt_sched_class"
    // is hoisted to rank #1 on the Schedule tab when the current wall-clock time
    // falls inside its activation window on a selected day of week.
    //
    // rtPriority           — 1–99; higher preempts lower (Linux sched_priority)
    // rtPolicy             — "FIFO" = no rotation, "RR" = round-robin among equals
    // rtActiveDays         — bitmask: bit 0 = Sun, 1 = Mon … 6 = Sat; 0 = disabled
    // rtActivationHour     — 0–23  wall-clock hour the window opens
    // rtActivationMinute   — 0–59
    // rtActivationSecond   — 0–59
    // rtSliceTimeoutSeconds— 1–604800 (1s – 7d); how long the window stays open

    val rtPriority: Int = 50,
    val rtPolicy: String = "RR",
    val rtActiveDays: Int = 0,
    val rtActivationHour: Int = 0,
    val rtActivationMinute: Int = 0,
    val rtActivationSecond: Int = 0,
    val rtSliceTimeoutSeconds: Long = 0L,

    // ── Load factor / load average ────────────────────────────────────────────
    //
    // Mirrors the Linux system load average, adapted per-task.
    //
    // loadFactor — the task's instantaneous load contribution while it is running
    //              (analogous to how many run-queue slots the task occupies).
    //              Default 1.00 = behaves like one ordinary runnable task.
    //
    // loadAverage / loadLastUpdateEpoch — the persisted exponentially-weighted
    //              moving average (EWMA) of this task's load, and the epoch ms at
    //              which it was last advanced.  Decays toward `loadFactor` while
    //              the task is running and toward 0 while idle, over a 24-hour
    //              smoothing window (LOAD_WINDOW_SECONDS).  Computed lazily from
    //              elapsed wall-time (no background sampler) — see LoadRule.
    //
    // The stats bar shows the SUM of every task's current loadAverage.

    val loadFactor: Double = 1.00,
    // true  = value is inherited from the nearest ancestor that has an explicit
    //         loadFactor; the repository propagates parent changes automatically.
    // false = value was manually assigned by the user and is not auto-updated.
    val loadFactorInherited: Boolean = false,
    var loadAverage: Double = 0.0,
    var loadLastUpdateEpoch: Long = 0L,

    // ── Per-dimension EWMA state (three separate decay windows) ───────────────
    //
    // Each slider dimension (Cognitive, Physical, Emotional) has its own EWMA
    // that decays at a physiologically-calibrated rate:
    //   Cognitive  τ =  6 h  — recovers within a working day
    //   Physical   τ = 18 h  — recovers with overnight sleep
    //   Emotional  τ = 60 h  — lingers across 2–3 days
    //
    // loadAverage (above) is kept as the combined weighted-sum output (0–100)
    // that the stats bar displays.  The three per-dimension values are the
    // intermediate state from which that sum is computed.
    //
    // All six fields default to 0 (no history).  Existing tasks that were
    // persisted before this schema version naturally start from 0 on their
    // next run; the combined loadAverage will rebuild correctly from that point.

    var loadAvgCognitive: Double = 0.0,
    var loadLastUpdateCognitive: Long = 0L,
    var loadAvgPhysical: Double = 0.0,
    var loadLastUpdatePhysical: Long = 0L,
    var loadAvgEmotional: Double = 0.0,
    var loadLastUpdateEmotional: Long = 0L,

    // ── Sleep / wake ──────────────────────────────────────────────────────────
    //
    // A sleeping task is hidden everywhere and behaves as if it did not exist
    // (no list row, no scheduling, no share of the sibling average) until its
    // wake time passes — see [SleepRules] and TaskRepository.wakeExpired.
    //
    // sleepDurationSeconds — user setting (Edit screen, 1 s … 365 d, 0 = unset):
    //              how long the moon button puts this task to sleep for.
    // sleepUntilEpoch      — wall-clock epoch ms the task wakes at; 0 = awake.
    //              Stays > 0 until the wake pass runs, which re-places the task
    //              in its queue and resets this to 0.
    // sleepLag             — EEVDF lag captured when the task fell asleep
    //              (clamped to one slice); restored on wake like Linux's vlag.
    //
    // Read by the list/scheduler on EVERY refresh, which is why these live on
    // the row (a join on that path costs frame time) — see the freeze test.
    val sleepDurationSeconds: Long = 0L,
    override var sleepUntilEpoch: Long = 0L,
    var sleepLag: Double = 0.0,

    // ── Semaphore (group admission control) ───────────────────────────────────
    //
    // A group with semaphoreEnabled admits at most semaphoreLimit of its DIRECT
    // children at a time; the others WAIT, hidden like a sleeping task — see
    // [SemaphoreRules] for the whole contract.
    //
    // semaphoreEnabled  — on the GROUP: the semaphore is active. Persists while
    //              the group is not a container; only the user turns it off.
    // semaphoreLimit    — on the GROUP: number of slots (1…64, default 4).
    // semaphoreHeld     — on the CHILD: it holds one of its parent's slots.
    // semaphoreQueuedAt — on the CHILD: arrival stamp, orders the FIFO queue;
    //              0 = never stamped (it was already there when the semaphore
    //              was switched on). Both child fields are owned by the
    //              semaphore rules — callers' copies never overwrite them.
    //
    // Read by the list/scheduler on EVERY refresh (same reason as the sleep
    // columns), so they live on the row — see the freeze test.
    override val semaphoreEnabled: Boolean = false,
    override val semaphoreLimit: Int = SemaphoreRules.DEFAULT_LIMIT,
    override var semaphoreHeld: Boolean = false,
    override var semaphoreQueuedAt: Long = 0L
) : QueueEntry {
    /** True while this task's OWN sleep is active (a sleeping ancestor is checked by [SleepRules]). */
    override val isAsleep: Boolean get() = sleepUntilEpoch > 0L

    /** Effective EEVDF weight. Uses auto-calc value when available, else falls back to priority. */
    val weight: Double get() = internalWeight ?: priority.toDouble()

    // ── Quota helpers: the rule is task-scheduling's (QuotaRule) ─────────────────────────────────────────────────────────

    /** What the quota box needs to know of this task (`QuotaPlug.READ`). */
    fun quotaQuestion(nowMs: Long) = QuotaQuestion(name, quotaSeconds, quotaPeriodSeconds, quotaPeriodStartEpoch, quotaUsedSeconds, nowMs)

    /** True when this task has an active quota configured (quotaSeconds > 0). */
    val isQuotaEnabled: Boolean get() = quotaSeconds > 0L

    /**
     * Current effective quota used, decayed continuously by wall-clock time.
     *
     * Budget replenishes at a constant rate of (quotaSeconds / quotaPeriodSeconds)
     * seconds per second — a linear drain that produces a smooth reverse-clock effect.
     *
     * At the end of every run RunAccount stores this value, with that time as
     * quotaPeriodStartEpoch, so the decay always restarts cleanly from the new baseline.
     *
     * Example: quota=5min=300s, period=10min=600s, used=20min=1200s
     *   rate = 300/600 = 0.5 s/s
     *   t+0min  → 1200 − 0   = 1200s (−15m)
     *   t+5min  → 1200 − 150 = 1050s (−12m 30s)
     *   t+10min → 1200 − 300 =  900s (−10m)
     *   t+30min → 1200 − 900 =  300s (0  — at quota)
     *   t+40min → 1200 −1200 =    0s (+5m — full budget)
     *
     * @param nowMs the caller's own single sampled "now" (kernel rule 1) —
     * never read from `System.currentTimeMillis()` here, so a display and a
     * scheduling decision computed in the same pass can never disagree about
     * how much quota is left.
     */
    fun currentQuotaUsed(nowMs: Long): Long =
        QuotaRule.used(Usage(quotaPeriodStartEpoch, quotaUsedSeconds), quotaSeconds, quotaPeriodSeconds, nowMs)

    /** True when the task has consumed ≥ its quota for the current period. */
    fun isQuotaExceeded(nowMs: Long): Boolean = QuotaRule.isOver(currentQuotaUsed(nowMs), quotaSeconds)

    /** Milliseconds until it is no longer over its quota; null when it is not. */
    fun quotaBackInMs(nowMs: Long): Long? =
        QuotaRule.backInMs(Usage(quotaPeriodStartEpoch, quotaUsedSeconds), quotaSeconds, quotaPeriodSeconds, nowMs)

    /**
     * True when quota usage is in the warning zone (≥ 80 % but not yet exceeded).
     */
    fun isQuotaWarning(nowMs: Long): Boolean = QuotaRule.isNearly(currentQuotaUsed(nowMs), quotaSeconds)

    /**
     * Remaining quota seconds relative to the current decayed used value.
     *  -1  → quota not enabled
     *   0  → exceeded or exactly at limit
     *  > 0 → time left
     */
    fun quotaRemainingSeconds(nowMs: Long): Long = QuotaRule.left(currentQuotaUsed(nowMs), quotaSeconds)

    /**
     * Overflow seconds beyond quota (positive when exceeded, else 0).
     */
    fun quotaOverflowSeconds(nowMs: Long): Long = QuotaRule.beyond(currentQuotaUsed(nowMs), quotaSeconds)

    /**
     * 0–100 bar progress.
     *
     * Normal  (not exceeded): usage fraction, 0→100 as budget fills.
     * Exceeded               : overflow fraction, drains from >0 back to 0 as debt
     *                          replenishes — gives a reverse-clock feel on the bar.
     */
    fun quotaProgressPercent(nowMs: Long): Int {
        if (!isQuotaEnabled || quotaSeconds == 0L) return 0
        return if (isQuotaExceeded(nowMs))
            (quotaOverflowSeconds(nowMs) * 100L / quotaSeconds).toInt().coerceIn(0, 100)
        else
            (currentQuotaUsed(nowMs) * 100L / quotaSeconds).toInt().coerceIn(0, 100)
    }

    /** The load at [nowMs]. [effort]: what it climbs towards since its start, when it is running; null: it rests. */
    fun loadAt(nowMs: Long, effort: Effort?): Effort {
        val last = if (loadLastUpdateEpoch == 0L) null else Load(loadLastUpdateEpoch, Effort(loadAvgCognitive, loadAvgPhysical, loadAvgEmotional))
        return when {
            effort != null && startTimeEpoch > 0L -> LoadRule.afterRun(last, startTimeEpoch, nowMs, effort).effort
            last != null                          -> LoadRule.rested(last, nowMs).effort
            else                                  -> Effort.NONE
        }
    }

    // ── Scheduler class helpers ───────────────────────────────────────────────

    /** True when this task uses a non-default scheduler class. */
    val isSchedulerClassOverridden: Boolean
        get() = schedulerClass != "fair_sched_class"

    /** True when SCHED_DEADLINE parameters are configured. */
    val isDlConfigured: Boolean
        get() = schedulerClass == "dl_sched_class" &&
            dlRuntimeSeconds > 0L && dlDeadlineSeconds > 0L

    // ── SCHED_FIFO / SCHED_RR helpers ─────────────────────────────────────────

    /**
     * True when this task has a valid RT configuration: rt_sched_class selected,
     * at least one day enabled, and a non-zero slice timeout.
     */
    val isRtConfigured: Boolean
        get() = schedulerClass == "rt_sched_class" &&
            rtActiveDays != 0 &&
            rtSliceTimeoutSeconds > 0L

    /**
     * Activation time expressed as seconds-since-midnight for efficient window
     * arithmetic inside RtScheduler.
     */
    val rtActivationSecondOfDay: Long
        get() = rtActivationHour * 3_600L + rtActivationMinute * 60L + rtActivationSecond

    /**
     * Effective period in seconds: uses [dlPeriodSeconds] when set, otherwise
     * falls back to [dlDeadlineSeconds] — matching Linux SCHED_DEADLINE default
     * where period == deadline when sched_period is not explicitly set.
     */
    val dlEffectivePeriodSeconds: Long
        get() = if (dlPeriodSeconds > 0L) dlPeriodSeconds else dlDeadlineSeconds

    /**
     * True when the DL task still has runtime budget in the current period and
     * therefore deserves rank #1 in the Schedule tab.
     *
     * Cases that return true:
     *  - [isDlConfigured] and no period has started yet (fresh task, full budget)
     *  - [isDlConfigured] and the current wall-clock period has fully elapsed
     *    (budget automatically replenished → new period is imminent)
     *  - [isDlConfigured] and used runtime < allocated runtime within the period
     */
    fun isDlBudgetActive(nowMs: Long): Boolean = dlRuntimeRemainingSeconds(nowMs) > 0L

    /**
     * Seconds of runtime budget remaining in the current DL period.
     * Returns [dlRuntimeSeconds] when no period has started or the period has
     * elapsed (full replenishment), and 0 when the budget is exhausted.
     */
    fun dlRuntimeRemainingSeconds(nowMs: Long): Long = if (!isDlConfigured) 0L else
        DeadlineRule.left(Usage(dlPeriodStartEpoch, dlRuntimeUsedSeconds), dlEffectivePeriodSeconds, dlRuntimeSeconds, nowMs)

    /**
     * Seconds remaining until the current DL period resets.
     * 0 when no period has started or the period has already elapsed.
     */
    fun dlPeriodRemainingSeconds(nowMs: Long): Long =
        if (!isDlConfigured) 0L else DeadlineRule.untilNewPeriod(dlPeriodStartEpoch, dlEffectivePeriodSeconds, nowMs)

    /** The moment this deadline task should be done, in the period that [nowMs] falls in. */
    fun dlDeadlineAt(nowMs: Long): Long = DeadlineRule.deadlineAt(dlPeriodStartEpoch, dlEffectivePeriodSeconds, dlDeadlineSeconds, nowMs)

    /** When the next deadline period starts, seen from [nowMs]; null when none was opened yet. */
    fun nextDlPeriod(nowMs: Long): Long? = DeadlineRule.nextPeriod(dlPeriodStartEpoch, dlEffectivePeriodSeconds, nowMs)

    val timeSliceDisplay: String get() {
        val h = timeSliceSeconds / 3600
        val m = (timeSliceSeconds % 3600) / 60
        val s = timeSliceSeconds % 60
        return when {
            h > 0 -> "${h}h ${m}m"
            m > 0 -> "${m}m ${s}s"
            else  -> "${s}s"
        }
    }

    val remainingDisplay: String get() {
        val h = remainingSeconds / 3600
        val m = (remainingSeconds % 3600) / 60
        val s = remainingSeconds % 60
        return when {
            h > 0 -> String.format("%d:%02d:%02d", h, m, s)
            else  -> String.format("%02d:%02d", m, s)
        }
    }

    /**
     * Live elapsed ms — correct whether running or paused.
     * Used for progress bar; never depends on the remainingSeconds cache.
     */
    val liveElapsedMs: Long get() =
        if (startTimeEpoch > 0L) accumulatedMs + (System.currentTimeMillis() - startTimeEpoch)
        else accumulatedMs

    val progressPercent: Int get() {
        val totalMs = timeSliceSeconds * 1000L
        if (totalMs == 0L) return 0
        return (liveElapsedMs * 100L / totalMs).toInt().coerceIn(0, 100)
    }
}
