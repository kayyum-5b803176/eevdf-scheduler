package com.eevdf.capabilities.addtaskscreen

import com.eevdf.capabilities.taskstorage.IdentityKind
import com.eevdf.capabilities.taskscheduling.SemaphoreRules
import com.eevdf.capabilities.taskstorage.TaskLoadFactor
import com.eevdf.capabilities.taskstorage.scheduling.RtScheduler

/**
 * The ISOLATED variant of the task editor (`task-edit-isolated.screen.yaml`): every setting is inline in its own card, as the
 * editor was before 7.0. It is the same screen logic as the merged page: the same [TaskDraft], the same inheriting from the
 * parent group, the same checks and the same Save. Only the way a value is entered differs: a field in a card instead of a
 * sheet behind an icon.
 *
 * [bindIsolated] wires each field both ways: an edit writes [TaskDraft]; [IsolatedForm.sync] writes [TaskDraft] back into the
 * fields (after the task loads, after a parent is chosen, after the identity number arrives). A field is only rewritten when
 * its value differs, so the cursor of a field being typed in is never moved.
 *
 * Merged-only handles (timing, load, limits and scheduler cards) are not used here; the show*Line functions of the merged page
 * return at once while [AddTaskActivity.form] is set.
 */

/** Where a failed Save points the person: a sheet on the merged page, the card on this one. */
internal enum class Part { IDENTITY, SLICE, RUN_CYCLE, SHARE, QUOTA, SLEEP, SEMAPHORE, CLASS }

internal class IsolatedForm(
    /** Writes the draft into every field and redraws the card lines. */
    val sync: () -> Unit,
    /** Scrolls to the card that holds [part] and shows what is wrong in it. */
    val reveal: (Part) -> Unit,
)

internal fun AddTaskActivity.reveal(part: Part) {
    val f = form
    if (f != null) { f.reveal(part); return }
    when (part) {
        Part.IDENTITY  -> openIdentitySheet()
        Part.SLICE     -> openTimeSliceSheet()
        Part.RUN_CYCLE -> openRunCycleSheet()
        Part.SHARE     -> openShareSheet()
        Part.QUOTA     -> openQuotaSheet()
        Part.SLEEP     -> openSleepSheet()
        Part.SEMAPHORE -> openSemaphoreSheet()
        Part.CLASS     -> openClassSettingsSheet()
    }
}

private const val DL = "dl_sched_class"
private const val RT = "rt_sched_class"
private val RT_DAY_NAMES = listOf("Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat")
private val RT_DAY_FLAGS = listOf(
    RtScheduler.DAY_SUN, RtScheduler.DAY_MON, RtScheduler.DAY_TUE, RtScheduler.DAY_WED,
    RtScheduler.DAY_THU, RtScheduler.DAY_FRI, RtScheduler.DAY_SAT,
)

private fun secsOf(text: String): Int = parseQuotaInput(text).toInt()
private fun textOf(seconds: Int): String = if (seconds <= 0) "" else formatQuotaDuration(seconds.toLong())
private fun delaySecsOf(text: String): Int = parseDelayInput(text).toInt()
private fun delayTextOf(seconds: Int): String = if (seconds <= 0) "" else "%02d-%02d".format(seconds / 60, seconds % 60)

internal fun AddTaskActivity.bindIsolated() {
    val s = screen
    val syncs = ArrayList<() -> Unit>()
    val errors = ArrayList<() -> Unit>()

    // ── Task detail ───────────────────────────────────────────────────────────
    taskCard = s.menu("task")
    taskCard.entry.onChange { draft.name = it; taskCard.entry.error = null }

    val description = s.text("description")
    description.onChange { draft.description = it }
    syncs += { if (description.text != draft.description) description.text = draft.description }

    val parent = s.pick("parent")
    parent.onTap { pickParent() }
    syncs += {
        parent.visible = groupsEnabled
        val name = draft.parentId?.let { pid -> groups.firstOrNull { it.id == pid }?.name }
        parent.text = name ?: "None (root level)"
    }

    // ── Time slice ────────────────────────────────────────────────────────────
    val sliceCard = s.menu("slice")
    val slice = s.duration("slice-time")
    slice.onChange {
        draft.slice = textOf(it)
        draft.sliceInherited = false          // typing your own slice ends "auto"
        slice.error = TaskChecks.duration(draft.slice, required = true)
        refreshCards()
    }
    syncs += {
        val want = secsOf(draft.slice)
        if (slice.seconds != want) slice.seconds = want
        sliceCard.metric = "slice " + sliceText(draft.slice) + if (draft.sliceInherited) " (auto — same as parent)" else ""
    }
    errors += { slice.error = TaskChecks.duration(draft.slice, required = true) }

    // ── Priority, wake: the same cards as the merged page ────────────────────
    bindPriority()
    bindWake()

    // ── Load factor ───────────────────────────────────────────────────────────
    val loadOn = s.toggle("load-manual")
    loadOn.bind({ draft.loadManual }, { draft.loadManual = it; refreshCards() })
    val scales = listOf(
        Triple(s.scale("load-cognitive"), { draft.cognitive }, { v: Int -> draft.cognitive = v }),
        Triple(s.scale("load-physical"), { draft.physical }, { v: Int -> draft.physical = v }),
        Triple(s.scale("load-emotional"), { draft.emotional }, { v: Int -> draft.emotional = v }),
    )
    for ((handle, get, put) in scales) {
        handle.bind(get, { v -> put(v); refreshCards() })
        syncs += { if (handle.value != get()) handle.value = get() }
    }
    syncs += {
        if (loadOn.checked != draft.loadManual) loadOn.checked = draft.loadManual
        val combined = TaskLoadFactor.compute(draft.cognitive, draft.physical, draft.emotional).toInt()
        loadOn.detail = "combined $combined / 100"
    }

    // ── Group and interrupt ───────────────────────────────────────────────────
    val group = s.toggle("group")
    group.bind({ draft.isGroup }, { draft.isGroup = it; refreshCards() })
    syncs += {
        s.visible("group", groupsEnabled)
        if (group.checked != draft.isGroup) group.checked = draft.isGroup
    }

    val interrupt = s.toggle("interrupt")
    interrupt.bind({ draft.interrupt }, { draft.interrupt = it; refreshCards() })
    val slot = s.select("interrupt-slot")
    slot.bind({ if (draft.interruptSlotB) "INT-B" else "INT-A" }, { draft.interruptSlotB = it == "INT-B"; refreshCards() })
    syncs += {
        if (interrupt.checked != draft.interrupt) interrupt.checked = draft.interrupt
        val want = if (draft.interruptSlotB) "INT-B" else "INT-A"
        if (slot.selected != want) slot.selected = want
        interrupt.detail = interruptConflict()?.let { "slot taken by \"${it.name}\"" }
    }

    // ── Task config ───────────────────────────────────────────────────────────
    val config = s.menu("config")
    val profile = s.select("profile")
    profile.bind({ taskTypeLabel(draft.taskType) }, { draft.taskType = taskTypeValue(it); refreshCards() })
    val delay = s.duration("delay")
    delay.onChange { draft.delay = delayTextOf(it); delay.error = TaskChecks.delay(draft.delay) }
    val rest = s.duration("rest")
    rest.onChange { draft.rest = delayTextOf(it); rest.error = TaskChecks.delay(draft.rest) }
    val repeat = s.number("repeat")
    repeat.onChange {
        draft.repeat = it?.toString().orEmpty()
        repeat.error = if (draft.repeat.isBlank()) null else TaskChecks.whole(draft.repeat, 0, 12)
    }
    val resume = s.select("resume")
    resume.bind({ resumeTypeLabels[resumeTypeValues.indexOf(draft.resume).coerceAtLeast(0)] },
        { draft.resume = resumeTypeValues.getOrElse(resumeTypeLabels.indexOf(it)) { "MIDDLE" } })
    syncs += {
        val want = taskTypeLabel(draft.taskType)
        if (profile.selected != want) profile.selected = want
        if (delay.seconds != delaySecsOf(draft.delay)) delay.seconds = delaySecsOf(draft.delay)
        if (rest.seconds != delaySecsOf(draft.rest)) rest.seconds = delaySecsOf(draft.rest)
        if (repeat.value != draft.repeat.toIntOrNull()) repeat.value = draft.repeat.toIntOrNull()
        val r = resumeTypeLabels[resumeTypeValues.indexOf(draft.resume).coerceAtLeast(0)]
        if (resume.selected != r) resume.selected = r
        config.metric = taskTypeLabel(draft.taskType).lowercase() + " · resume " + r.lowercase()
    }
    errors += {
        delay.error = TaskChecks.delay(draft.delay)
        rest.error = TaskChecks.delay(draft.rest)
        repeat.error = if (draft.repeat.isBlank()) null else TaskChecks.whole(draft.repeat, 0, 12)
    }

    // ── Realtime share ────────────────────────────────────────────────────────
    var shareUi = false           // the switch is not part of the draft: a share is on when it has a value
    val shareOn = s.toggle("share-on")
    shareOn.bind({ false }, {
        shareUi = it
        if (!it) { draft.share = ""; recalcWeightFromPinned() }
        refreshCards()
    })
    val share = s.text("share")
    share.onChange {
        draft.share = it
        share.error = TaskChecks.share(it, otherPinned())
        recalcWeightFromPinned()
        refreshCards()
    }
    syncs += {
        if (draft.share.isNotBlank() && !shareUi) { shareUi = true; shareOn.checked = true }
        if (share.text != draft.share) share.text = draft.share
        shareOn.detail = draft.share.trim().toDoubleOrNull()?.let { "${"%.2f".format(it)}% of siblings" }
    }
    errors += { share.error = TaskChecks.share(draft.share, otherPinned()) }

    // ── Quota ─────────────────────────────────────────────────────────────────
    var quotaUi = false
    val quotaOn = s.toggle("quota-on")
    quotaOn.bind({ false }, { quotaUi = it; if (!it) draft.quota = ""; refreshCards() })
    val quota = s.duration("quota")
    quota.onChange {
        draft.quota = textOf(it)
        quota.error = TaskChecks.duration(draft.quota, required = false) ?: TaskChecks.quota(draft.quota, draft.period)
        refreshCards()
    }
    val period = s.duration("period")
    period.onChange {
        draft.period = textOf(it)
        period.error = TaskChecks.duration(draft.period, required = true) ?: TaskChecks.quota(draft.quota, draft.period)
        refreshCards()
    }
    syncs += {
        if (draft.quota.isNotBlank() && !quotaUi) { quotaUi = true; quotaOn.checked = true }
        if (quota.seconds != secsOf(draft.quota)) quota.seconds = secsOf(draft.quota)
        if (period.seconds != secsOf(draft.period)) period.seconds = secsOf(draft.period)
        val q = parseQuotaInput(draft.quota)
        quotaOn.detail = if (q > 0L) "${formatQuotaDuration(q)} / ${formatQuotaDuration(parseQuotaInput(draft.period).coerceAtLeast(1L))}" else null
    }
    errors += {
        quota.error = TaskChecks.duration(draft.quota, required = false) ?: TaskChecks.quota(draft.quota, draft.period)
        period.error = TaskChecks.duration(draft.period, required = true) ?: TaskChecks.quota(draft.quota, draft.period)
    }

    // ── Sleep ─────────────────────────────────────────────────────────────────
    val sleepOn = s.toggle("sleep-on")
    sleepOn.bind({ draft.sleepOn }, { draft.sleepOn = it; refreshCards() })
    val sleep = s.duration("sleep-time")
    sleep.onChange {
        draft.sleep = textOf(it)
        sleep.error = TaskChecks.duration(draft.sleep, required = true)
        refreshCards()
    }
    syncs += {
        if (sleepOn.checked != draft.sleepOn) sleepOn.checked = draft.sleepOn
        if (sleep.seconds != secsOf(draft.sleep)) sleep.seconds = secsOf(draft.sleep)
        sleepOn.detail = parseQuotaInput(draft.sleep).takeIf { it > 0L }?.let { "for ${formatQuotaDuration(it)}" }
    }
    errors += { sleep.error = if (draft.sleepOn) TaskChecks.duration(draft.sleep, required = true) else null }

    // ── Semaphore (groups only) ───────────────────────────────────────────────
    val semOn = s.toggle("semaphore-on")
    semOn.bind({ draft.semaphoreOn }, { draft.semaphoreOn = it; refreshCards() })
    val slots = s.number("slots")
    slots.onChange {
        draft.semaphoreLimit = it?.toString().orEmpty()
        slots.error = TaskChecks.whole(draft.semaphoreLimit, SemaphoreRules.MIN_LIMIT, SemaphoreRules.MAX_LIMIT)
    }
    syncs += {
        s.visible("semaphore-on", slotsAvailable())
        if (semOn.checked != draft.semaphoreOn) semOn.checked = draft.semaphoreOn
        if (slots.value != draft.semaphoreLimit.toIntOrNull()) slots.value = draft.semaphoreLimit.toIntOrNull()
    }
    errors += {
        slots.error = if (draft.semaphoreOn && slotsAvailable())
            TaskChecks.whole(draft.semaphoreLimit, SemaphoreRules.MIN_LIMIT, SemaphoreRules.MAX_LIMIT) else null
    }

    // ── Scheduler class ───────────────────────────────────────────────────────
    val schedOn = s.toggle("scheduler")
    schedOn.bind({ draft.schedulerOn }, { draft.schedulerOn = it; refreshCards() })
    val classBox = s.select("sched-class")
    classBox.bind({ classBox.options.getOrNull(schedulerClassValues.indexOf(draft.schedulerClass)) }, { picked ->
        draft.schedulerClass = schedulerClassValues.getOrElse(classBox.options.indexOf(picked)) { "fair_sched_class" }
        refreshCards()
    })
    val dlRuntime = s.duration("dl-runtime")
    val dlDeadline = s.duration("dl-deadline")
    val dlPeriod = s.duration("dl-period")
    val dlCheck = { TaskChecks.deadline(draft.dlRuntime, draft.dlDeadline, draft.dlPeriod) }
    dlRuntime.onChange { draft.dlRuntime = textOf(it); dlRuntime.error = dlCheck() }
    dlDeadline.onChange { draft.dlDeadline = textOf(it); dlRuntime.error = dlCheck() }
    dlPeriod.onChange { draft.dlPeriod = textOf(it); dlRuntime.error = dlCheck() }
    val dlSync = s.pick("dl-sync")
    dlSync.onTap { confirmRtSync() }
    val rtPriority = s.scale("rt-priority")
    rtPriority.bind({ draft.rtPriority }, { draft.rtPriority = it })
    val rtPolicy = s.select("rt-policy")
    rtPolicy.bind({ rtPolicy.options.getOrNull(if (draft.rtPolicy == "FIFO") 1 else 0) },
        { draft.rtPolicy = if (rtPolicy.options.indexOf(it) == 1) "FIFO" else "RR" })
    val rtDays = s.chips("rt-days")
    rtDays.onChange { on ->
        var flags = 0
        RT_DAY_NAMES.forEachIndexed { i, name -> if (name in on) flags = flags or RT_DAY_FLAGS[i] }
        draft.rtDays = flags
    }
    val rtActivation = s.text("rt-activation")
    rtActivation.onChange { draft.rtActivation = it; rtActivation.error = TaskChecks.activation(it) }
    val rtTimeout = s.duration("rt-timeout")
    rtTimeout.onChange { draft.rtTimeout = textOf(it); rtTimeout.error = TaskChecks.duration(draft.rtTimeout, required = false) }
    syncs += {
        if (schedOn.checked != draft.schedulerOn) schedOn.checked = draft.schedulerOn
        val label = classBox.options.getOrNull(schedulerClassValues.indexOf(draft.schedulerClass))
        if (classBox.selected != label) classBox.selected = label
        schedOn.detail = schedulerClassShort[schedulerClassValues.indexOf(draft.schedulerClass).coerceAtLeast(0)]
        val dl = draft.schedulerClass == DL
        val rt = draft.schedulerClass == RT
        for (f in listOf(dlRuntime, dlDeadline, dlPeriod)) f.visible = dl
        dlSync.visible = dl
        for (f in listOf(rtActivation)) f.visible = rt
        rtTimeout.visible = rt
        rtPriority.visible = rt
        rtPolicy.visible = rt
        rtDays.visible = rt
        if (dlRuntime.seconds != secsOf(draft.dlRuntime)) dlRuntime.seconds = secsOf(draft.dlRuntime)
        if (dlDeadline.seconds != secsOf(draft.dlDeadline)) dlDeadline.seconds = secsOf(draft.dlDeadline)
        if (dlPeriod.seconds != secsOf(draft.dlPeriod)) dlPeriod.seconds = secsOf(draft.dlPeriod)
        dlSync.text = if (pendingDlPeriodStartEpoch != 0L) formatRtSyncTimestamp(pendingDlPeriodStartEpoch) else "Not set"
        if (rtPriority.value != draft.rtPriority) rtPriority.value = draft.rtPriority
        val policy = rtPolicy.options.getOrNull(if (draft.rtPolicy == "FIFO") 1 else 0)
        if (rtPolicy.selected != policy) rtPolicy.selected = policy
        val days = RT_DAY_NAMES.filterIndexed { i, _ -> draft.rtDays and RT_DAY_FLAGS[i] != 0 }.toSet()
        if (rtDays.selected != days) rtDays.selected = days
        if (rtActivation.text != draft.rtActivation) rtActivation.text = draft.rtActivation
        if (rtTimeout.seconds != secsOf(draft.rtTimeout)) rtTimeout.seconds = secsOf(draft.rtTimeout)
    }
    errors += {
        if (draft.schedulerOn && draft.schedulerClass == DL) dlRuntime.error = dlCheck()
        if (draft.schedulerOn && draft.schedulerClass == RT) {
            rtActivation.error = TaskChecks.activation(draft.rtActivation)
            rtTimeout.error = TaskChecks.duration(draft.rtTimeout, required = false)
        }
    }

    // ── Identity ──────────────────────────────────────────────────────────────
    val kind = s.select("kind")
    kind.bind({ draft.kind.label }, { picked ->
        draft.kind = IdentityKind.values().firstOrNull { it.label == picked } ?: IdentityKind.DEFAULT
        revalidateParentForKind()
        refreshIdentityId()
        refreshCards()
    })
    syncs += { if (kind.selected != draft.kind.label) kind.selected = draft.kind.label }

    // The cards that show a line or a state of their own on the merged page too.
    form = IsolatedForm(
        sync = { for (f in syncs) f() },
        reveal = { part ->
            for (e in errors) e()
            val card = when (part) {
                Part.IDENTITY  -> "identity"
                Part.SLICE     -> "slice"
                Part.RUN_CYCLE -> "config"
                Part.SHARE     -> "share-on"
                Part.QUOTA     -> "quota-on"
                Part.SLEEP     -> "sleep-on"
                Part.SEMAPHORE -> "semaphore-on"
                Part.CLASS     -> "scheduler"
            }
            screen.reveal(card)
        },
    )
}
