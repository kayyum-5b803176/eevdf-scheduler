package com.eevdf.capabilities.addtaskscreen

import com.eevdf.capabilities.taskstorage.IdentityKind
import com.eevdf.capabilities.taskscheduling.SemaphoreRules
import com.eevdf.capabilities.taskstorage.TaskLoadFactor

/**
 * Everything the person has entered on the task screen, as plain values. The cards and sheets read and write this; Save
 * reads it. Text that is typed stays text here (the sheets check it as you type, Save checks it again with the same
 * rules in task-input.kt), so a half-typed value is never lost when a sheet closes.
 */
internal class TaskDraft {
    // ── Task ──────────────────────────────────────────────────────────────────
    var name = ""
    var description = ""
    var kind: IdentityKind = IdentityKind.DEFAULT
    /** Null = root level. */
    var parentId: String? = null
    var isGroup = false
    var interrupt = false
    var interruptSlotB = false

    // ── Timing ────────────────────────────────────────────────────────────────
    /** Time slice as typed ("1h30m"); empty = not set (Save asks for it). */
    var slice = ""
    /** True while the slice is the parent's, until the person types their own. */
    var sliceInherited = false
    var sleepOn = false
    var sleep = ""
    /** DEFAULT / NOTIFICATION / ALARM / CUSTOM. */
    var taskType = "DEFAULT"
    var delay = ""
    var rest = ""
    var repeat = ""
    /** MIDDLE / INITIAL. Global: it applies to every task type. */
    var resume = "MIDDLE"

    // ── Priority and load ─────────────────────────────────────────────────────
    var priority = 4
    /** False = the load factor is inherited from the parent (the three scales below then show the inherited values). */
    var loadManual = false
    var cognitive = TaskLoadFactor.DEFAULT_COGNITIVE
    var physical = TaskLoadFactor.DEFAULT_PHYSICAL
    var emotional = TaskLoadFactor.DEFAULT_EMOTIONAL

    // ── Limits ────────────────────────────────────────────────────────────────
    /** Empty = no quota. */
    var quota = ""
    var period = "1d"
    /** Pinned share as typed; empty = follows priority. */
    var share = ""
    /** The weight worked out from [share]; null while there is no valid share. */
    var autoWeight: Double? = null
    var semaphoreOn = false
    var semaphoreLimit = SemaphoreRules.DEFAULT_LIMIT.toString()

    // ── Scheduler class ───────────────────────────────────────────────────────
    var schedulerOn = false
    var schedulerClass = "fair_sched_class"
    var dlRuntime = ""
    var dlDeadline = ""
    var dlPeriod = ""
    var rtPriority = 50
    var rtPolicy = "RR"
    var rtDays = 0
    /** "HH:MM:SS" (or shorter); empty = 00:00:00. */
    var rtActivation = ""
    var rtTimeout = ""

    // ── Wake ──────────────────────────────────────────────────────────────────
    var wake = WAKE_PROFILE_DEFAULT
}
