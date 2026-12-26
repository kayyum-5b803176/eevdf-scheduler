package com.eevdf.capabilities.taskwake

import com.eevdf.kernel.eventbus.RestoreRequest
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Pure rules of the scheduled wake — no Android, no clock of its own, no database.
 *
 *  • which task may preempt which ([canPreempt]),
 *  • what to do with a wake that is due ([decide]),
 *  • turning the prompt's six numbers into a time ([alarmTarget], [timerTarget]),
 *  • the text of the state popup ([formatRemaining], [formatTarget]).
 */
object WakeRules {

    // ── Class comparison ──────────────────────────────────────────────────────

    /** Higher outranks lower: stop > deadline > realtime > fair > idle. Unknown counts as fair. */
    fun classRank(schedulerClass: String): Int = when (schedulerClass) {
        "stop_sched_class"  -> 4
        "dl_sched_class"    -> 3
        "rt_sched_class"    -> 2
        "fair_sched_class"  -> 1
        "idle_sched_class"  -> 0
        else                -> 1
    }

    /**
     * The number that orders two tasks of the SAME class: `rtPriority` for realtime (Linux
     * sched_priority, 1–99), otherwise the task's own `priority` — which is its EEVDF weight, so
     * a higher number is a higher priority.
     */
    fun effectivePriority(schedulerClass: String, priority: Int, rtPriority: Int): Int =
        if (schedulerClass == "rt_sched_class") rtPriority else priority

    /**
     * May the waking task preempt the current one?
     *
     *   • a higher class — yes;
     *   • the same class and the same priority — yes (a wake is allowed to take over from an
     *     equal);
     *   • the same class and a higher priority — yes;
     *   • the same class and a LOWER priority, or a lower class — no: the current task's higher
     *     class or priority protects it.
     *
     * Priorities are [effectivePriority] values.
     */
    fun canPreempt(wakeClass: String, wakePriority: Int, currentClass: String, currentPriority: Int): Boolean {
        val w = classRank(wakeClass)
        val c = classRank(currentClass)
        return if (w != c) w > c else wakePriority >= currentPriority
    }

    /**
     * [canPreempt] with Linux's rule inside a class, for the "linux preemption rule" setting:
     *
     *   • a different class — as [canPreempt]: the higher class wins;
     *   • realtime against realtime — only a STRICTLY higher priority wins; an equal priority never does
     *     (FIFO runs until it blocks, RR only rotates when its slice ends);
     *   • deadline against deadline — only a STRICTLY earlier absolute deadline ([wakeDeadlineMs] <
     *     [currentDeadlineMs], epoch ms) wins;
     *   • any other class (fair, idle, stop) — as [canPreempt], equal priority included: ordinary tasks have no
     *     Linux "priority" to compare here, and that is left as it was.
     *
     * Declared classes are compared, not what each task is acting as: a wake someone armed on purpose is not
     * dropped because a deadline budget is spent or a realtime window is closed (a class wake, which nobody armed,
     * does treat such a task as fair — see [ClassWakeRules.effectiveClass]).
     */
    fun canPreemptLinux(
        wakeClass: String, wakePriority: Int, wakeDeadlineMs: Long,
        currentClass: String, currentPriority: Int, currentDeadlineMs: Long,
    ): Boolean {
        if (classRank(wakeClass) != classRank(currentClass)) return canPreempt(wakeClass, wakePriority, currentClass, currentPriority)
        return when (wakeClass) {
            "rt_sched_class" -> wakePriority > currentPriority
            "dl_sched_class" -> wakeDeadlineMs < currentDeadlineMs
            else             -> canPreempt(wakeClass, wakePriority, currentClass, currentPriority)
        }
    }

    // ── What a due wake does ──────────────────────────────────────────────────

    enum class Decision {
        /** The wake task is already the current task: nothing to ask, the wake is simply cleared. */
        CLEAR_SELF,
        /** Show the preempt card (Preempt when something is current, Select when nothing is). */
        SHOW_CARD,
        /** The current task has a higher class or priority: keep waiting, look again when it changes. */
        BLOCKED,
    }

    /**
     * [hasCurrent] — a task is in the timer card, running OR paused (it still blocks).
     * [currentIsWakeTask] — that task is the one waking.
     * [canPreemptCurrent] — see [canPreempt]; ignored when nothing is current.
     */
    fun decide(hasCurrent: Boolean, currentIsWakeTask: Boolean, canPreemptCurrent: Boolean): Decision = when {
        hasCurrent && currentIsWakeTask -> Decision.CLEAR_SELF
        !hasCurrent                     -> Decision.SHOW_CARD
        canPreemptCurrent               -> Decision.SHOW_CARD
        else                            -> Decision.BLOCKED
    }

    // ── A wake shared with other devices (7.78.0) ─────────────────────────────

    /** What this device has to do so that its alarm and card follow the shared wake. */
    enum class Follow {
        /** Nothing: they agree. */
        KEEP,
        /** Set the phone's alarm: the wake is new here, or its time is still ahead. */
        ARM,
        /** The card is up for a wake that was moved to a later time: take the card away and set the alarm. */
        MOVE,
        /** Answered or cancelled on another device: no alarm, no card, no ring. */
        CLOSE,
    }

    /** [targetEpochMs] is the shared part (0 = off); [phase] is where this device is with it, empty when the row came from another one. */
    fun follow(targetEpochMs: Long, phase: String, nowMs: Long): Follow {
        val off = phase == "IDLE" || phase.isEmpty()
        return when {
            targetEpochMs <= 0L -> if (phase == "IDLE") Follow.KEEP else Follow.CLOSE
            off -> Follow.ARM
            targetEpochMs <= nowMs -> Follow.KEEP                       // due: the evaluation takes it from here
            phase == "CARD" -> Follow.MOVE
            else -> Follow.ARM
        }
    }

    /** A due wake whose task is not here is kept this long, because the task may still be on its way from the other device. */
    const val ORPHAN_AFTER_MS = 24 * 60 * 60 * 1000L

    /** A wake whose time passed this long ago is labelled "missed" (the phone was off, the app closed…). */
    const val MISSED_AFTER_MS = RestoreRequest.MISSED_AFTER_MS      // one app-wide rule, in the kernel

    fun isMissed(targetEpochMs: Long, nowMs: Long): Boolean = nowMs - targetEpochMs > MISSED_AFTER_MS

    // ── The input popup ───────────────────────────────────────────────────────

    /**
     * The mode the prompt opens in: the one this TASK's wake was last set with ([stored] is the `mode`
     * of its `task_wake` row, which survives the wake being cleared), or Alarm when it never had one
     * (or the value is unrecognised). The values are `TaskWake.MODE_ALARM` / `MODE_TIMER`.
     */
    fun initialMode(stored: String?): String = if (stored == "TIMER") "TIMER" else "ALARM"

    /** What the popup's ⓘ explains for [mode] (the same wording the popup used to print under the mode row). */
    fun modeInfo(mode: String): String =
        if (mode == "TIMER") "Fires this long from now — Day, Month, Year are how many, not a date"
        else "Fires on this date and time (24 h)"

    // ── Prompt numbers → time ─────────────────────────────────────────────────

    /** The prompt's boxes. ALARM: a calendar date and time. TIMER: the same boxes as a duration. */
    data class Fields(val day: Int, val month: Int, val year: Int, val hour: Int, val minute: Int, val second: Int)

    /**
     * ALARM mode: the instant of that date and time in [zone], or null when the date
     * does not exist (31 Feb), a box is out of range, or it is not in the future.
     */
    fun alarmTarget(f: Fields, nowMs: Long, zone: TimeZone = TimeZone.getDefault()): Long? {
        if (f.year !in 2000..2200 || f.month !in 1..12 || f.day !in 1..31 ||
            f.hour !in 0..23 || f.minute !in 0..59 || f.second !in 0..59) return null
        val cal = Calendar.getInstance(zone).apply {
            isLenient = false
            clear()
            set(f.year, f.month - 1, f.day, f.hour, f.minute, f.second)
        }
        val t = try { cal.timeInMillis } catch (e: IllegalArgumentException) { return null }
        return t.takeIf { it > nowMs }
    }

    /**
     * TIMER mode: [nowMs] plus years, months, days (calendar arithmetic, so "1 month"
     * is a real month) plus hours, minutes, seconds. Null when every box is zero,
     * one is negative or absurdly large, or the result would not be in the future.
     */
    fun timerTarget(f: Fields, nowMs: Long, zone: TimeZone = TimeZone.getDefault()): Long? {
        val all = listOf(f.year, f.month, f.day, f.hour, f.minute, f.second)
        if (all.any { it < 0 } || all.all { it == 0 }) return null
        if (f.year > 100 || f.month > 1_200 || f.day > 36_500 || f.hour > 876_000 || f.minute > 52_560_000 || f.second > 2_000_000_000) return null
        val cal = Calendar.getInstance(zone).apply {
            timeInMillis = nowMs
            add(Calendar.YEAR, f.year)
            add(Calendar.MONTH, f.month)
            add(Calendar.DAY_OF_MONTH, f.day)
            add(Calendar.HOUR_OF_DAY, f.hour)
            add(Calendar.MINUTE, f.minute)
            add(Calendar.SECOND, f.second)
        }
        return cal.timeInMillis.takeIf { it > nowMs }
    }

    /** [targetMs] broken into the prompt's six boxes in [zone] — used to prefill an existing alarm. */
    fun fieldsOf(targetMs: Long, zone: TimeZone = TimeZone.getDefault()): Fields {
        val c = Calendar.getInstance(zone).apply { timeInMillis = targetMs }
        return Fields(
            day = c.get(Calendar.DAY_OF_MONTH), month = c.get(Calendar.MONTH) + 1, year = c.get(Calendar.YEAR),
            hour = c.get(Calendar.HOUR_OF_DAY), minute = c.get(Calendar.MINUTE), second = c.get(Calendar.SECOND),
        )
    }

    // ── Text ──────────────────────────────────────────────────────────────────

    /** "2d 11:00:03" for two days and a bit, "00:05:09" under a day, "now" when it is not in the future. */
    fun formatRemaining(ms: Long): String {
        if (ms <= 0L) return "now"
        val totalSeconds = ms / 1_000L
        val days = totalSeconds / 86_400L
        val h = (totalSeconds % 86_400L) / 3_600L
        val m = (totalSeconds % 3_600L) / 60L
        val s = totalSeconds % 60L
        val clock = String.format(Locale.US, "%02d:%02d:%02d", h, m, s)
        return if (days > 0) "${days}d $clock" else clock
    }

    /** "Fri 21 Nov 2026 14:30:00" */
    fun formatTarget(ms: Long, zone: TimeZone = TimeZone.getDefault(), locale: Locale = Locale.getDefault()): String =
        SimpleDateFormat("EEE d MMM yyyy HH:mm:ss", locale).apply { timeZone = zone }.format(Date(ms))
}
