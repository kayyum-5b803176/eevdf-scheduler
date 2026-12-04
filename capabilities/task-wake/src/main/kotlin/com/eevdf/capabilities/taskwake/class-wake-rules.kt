package com.eevdf.capabilities.taskwake

import com.eevdf.kernel.eventbus.ClassWakeCause

/**
 * Pure rules of the CLASS wake — a deadline or realtime task that became runnable by itself. No Android,
 * no clock of its own, no database; the caller passes every fact in.
 *
 * They follow how Linux decides whether a waking task preempts the running one (`wakeup_preempt`):
 *
 *   • only RUNNABLE tasks take part — the caller never offers a task that is asleep, finished, queued
 *     behind a semaphore or hidden by a sleeping group (a run queue holds runnable tasks only);
 *   • the class decides first: stop > deadline > realtime > fair > idle, and a higher class always wins;
 *   • inside the realtime class only a STRICTLY higher priority wins — an equal priority never preempts
 *     (FIFO runs until it blocks, RR only rotates when its slice ends);
 *   • inside the deadline class the EARLIER absolute deadline wins, and equal deadlines do not preempt;
 *   • a task that is throttled — a deadline task whose budget is spent, a realtime task outside its
 *     window — is not acting as its class at all: [effectiveClass] makes it a fair task, so it neither
 *     preempts as deadline/realtime nor blocks like one.
 *
 * The scheduled (alarm / timer) wake keeps its own rule, [WakeRules.canPreempt]; this file does not touch it.
 */
object ClassWakeRules {

    const val DL = "dl_sched_class"
    const val RT = "rt_sched_class"
    const val FAIR = "fair_sched_class"

    /** The only classes a class wake is about. */
    fun isClassWakeClass(schedulerClass: String): Boolean = schedulerClass == DL || schedulerClass == RT

    /**
     * The class a task is acting as RIGHT NOW. [dlHoldsBudget] is `Task.isDlBudgetActive(now)` (false when it
     * is not configured or its runtime is spent); [rtWindowOpen] is `RtScheduler.isRtWindowActive(task, now)`.
     * Stop and idle are returned as declared; an unknown class counts as fair.
     */
    fun effectiveClass(schedulerClass: String, dlHoldsBudget: Boolean, rtWindowOpen: Boolean): String =
        when (schedulerClass) {
            DL -> if (dlHoldsBudget) DL else FAIR
            RT -> if (rtWindowOpen) RT else FAIR
            "stop_sched_class", "idle_sched_class", FAIR -> schedulerClass
            else -> FAIR
        }

    /**
     * One task as the comparison sees it: the class it acts as, its realtime priority (RT only) and its
     * absolute deadline in epoch ms (DL only; [Long.MAX_VALUE] for everything else).
     */
    data class Entity(
        val effectiveClass: String,
        val rtPriority: Int = 0,
        val dlDeadlineMs: Long = Long.MAX_VALUE,
    )

    /** May [waking] preempt [current]? See the class comment. */
    fun canPreempt(waking: Entity, current: Entity): Boolean {
        val w = WakeRules.classRank(waking.effectiveClass)
        val c = WakeRules.classRank(current.effectiveClass)
        if (w != c) return w > c
        return when (waking.effectiveClass) {
            RT   -> waking.rtPriority > current.rtPriority          // strictly: equal priority never preempts
            DL   -> waking.dlDeadlineMs < current.dlDeadlineMs      // strictly earlier
            else -> false
        }
    }

    /** Orders two candidates, the one to ask about first being smaller: class, then priority / deadline. */
    fun compare(a: Entity, b: Entity): Int {
        val byClass = WakeRules.classRank(b.effectiveClass).compareTo(WakeRules.classRank(a.effectiveClass))
        if (byClass != 0) return byClass
        return when (a.effectiveClass) {
            RT   -> b.rtPriority.compareTo(a.rtPriority)
            DL   -> a.dlDeadlineMs.compareTo(b.dlDeadlineMs)
            else -> 0
        }
    }

    /**
     * The alarm target that was MISSED, or null. [armedAtMs] is the instant the alarm was last armed for (0 = none);
     * when that instant is already past at a start (boot, a restarted process) the alarm never fired for the
     * transitions due since — the phone was off, the app was force-stopped — and they are looked for from that instant.
     * A target that is still ahead was not missed.
     */
    fun missedAlarmTarget(armedAtMs: Long, nowMs: Long): Long? = armedAtMs.takeIf { it in 1..nowMs }

    // ── Deadline period arithmetic ────────────────────────────────────────────

    /**
     * Start of the deadline period that [nowMs] falls in. Periods repeat every [periodSeconds] from
     * [periodStartEpoch] whether or not the stored record has been rolled forward (the repository only
     * rolls it when the task runs). 0 = accounting never started: a period opens now.
     */
    fun dlEffectivePeriodStart(periodStartEpoch: Long, periodSeconds: Long, nowMs: Long): Long {
        if (periodStartEpoch <= 0L || periodSeconds <= 0L) return nowMs
        val periodMs = periodSeconds * 1_000L
        val elapsed = nowMs - periodStartEpoch
        if (elapsed < 0L) return periodStartEpoch
        return periodStartEpoch + (elapsed / periodMs) * periodMs
    }

    /** Absolute deadline of the period [nowMs] falls in: its start plus the relative deadline. */
    fun dlAbsoluteDeadline(periodStartEpoch: Long, periodSeconds: Long, deadlineSeconds: Long, nowMs: Long): Long =
        dlEffectivePeriodStart(periodStartEpoch, periodSeconds, nowMs) + deadlineSeconds * 1_000L

    /**
     * The first period boundary strictly after [afterMs], or null when accounting never started (no boundary
     * exists to wake at). Boundaries repeat, so a task that is not running still gets one every period.
     */
    fun nextDlBoundary(periodStartEpoch: Long, periodSeconds: Long, afterMs: Long): Long? {
        if (periodStartEpoch <= 0L || periodSeconds <= 0L) return null
        val periodMs = periodSeconds * 1_000L
        if (afterMs < periodStartEpoch) return periodStartEpoch + periodMs
        return periodStartEpoch + ((afterMs - periodStartEpoch) / periodMs + 1L) * periodMs
    }

    // ── Text ──────────────────────────────────────────────────────────────────

    /** "deadline" / "realtime p80" for a card line. */
    fun classLabel(effectiveClass: String, rtPriority: Int): String = when (effectiveClass) {
        DL   -> "deadline"
        RT   -> "realtime p$rtPriority"
        "stop_sched_class" -> "stop"
        "idle_sched_class" -> "idle"
        else -> "fair"
    }

    /** Why it woke, in a few words for the card / notification. */
    fun causeText(cause: ClassWakeCause): String = when (cause) {
        ClassWakeCause.SLEEP_EXPIRED     -> "woke from sleep"
        ClassWakeCause.SLOT_FREED        -> "got its semaphore slot"
        ClassWakeCause.RT_WINDOW_OPENED  -> "realtime window opened"
        ClassWakeCause.DL_PERIOD_STARTED -> "new deadline period"
    }
}
