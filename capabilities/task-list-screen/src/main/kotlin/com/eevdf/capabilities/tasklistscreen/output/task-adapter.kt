package com.eevdf.capabilities.tasklistscreen.output

import android.graphics.Color
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.eevdf.capabilities.tasklistscreen.NoticePhase
import com.eevdf.capabilities.designsystem.output.TaskCardStyler
import com.eevdf.capabilities.tasklistscreen.R
import com.eevdf.capabilities.tasklistscreen.TaskInstanceRef
import com.eevdf.capabilities.tasklistscreen.matchesInstance
import com.eevdf.capabilities.taskstorage.IdentityRules
import com.eevdf.capabilities.taskstorage.Task
import com.eevdf.capabilities.taskstorage.TaskDisplayItem
import com.eevdf.capabilities.taskstorage.TaskWake
import com.eevdf.capabilities.taskstorage.scheduling.RtScheduler

/**
 * RecyclerView adapter for the task list.
 *
 * This file owns:
 *   • adapter state (running/notice/display-pref fields)
 *   • public API surface (set* methods)
 *   • [onCreateViewHolder] / [onBindViewHolder] orchestration
 *   • payload constants
 *
 * Domain-specific logic is in sibling extension files:
 *   • TaskViewHolder.kt            — ViewHolder field declarations
 *   • TaskDiffCallback.kt          — DiffUtil.ItemCallback
 *   • Formatters.kt     — pure duration / SI format functions
 *   • UnitFormat.kt     — unitFormatEnabled-aware fmtFloat/Int/Dur
 *   • CardScale.kt   — applyCardScale / applyCompactMode / applySimpleMode
 *   • BindHelpers.kt    — priority label, pill colour, quota bind, bindQuotaOnly
 *   • NoticeSegments.kt — segmented notice-bar build and fill-update
 */
class TaskAdapter(
    private val onTaskClick:        (Task) -> Unit,
    private val onTaskLongClick:    (Task) -> Unit = {},
    /**
     * Long-press on a hardlink placement row. Receives the whole item so the
     * caller can pass the placement's [TaskDisplayItem.membershipId] on to the
     * edit screen (which then offers the ACL tab). When null, membership rows
     * fall back to [onTaskLongClick] exactly as before.
     */
    private val onMembershipLongClick: ((TaskDisplayItem) -> Unit)? = null,
    private val onDeleteClick:      (Task) -> Unit,
    private val onCompleteClick:    (Task) -> Unit,
    private val onRunClick:         (TaskDisplayItem) -> Unit,
    private val onGroupToggle:      (TaskDisplayItem) -> Unit,   // expand / collapse this group only
    private val onGroupToggleDeep:  (Task) -> Unit = {},  // expand / collapse this group + all descendants (long-press)
    private val onResetSliceClick:  (Task) -> Unit = {},
    private val onRevertClick:      (Task) -> Unit = {},
    /** Symlink row's timer icon tapped — must navigate to the target's real location, never run anything here. */
    private val onSymlinkNavigate:  (TaskDisplayItem) -> Unit = {},
    /** Hardlink placement row's timer icon tapped — selects the task credited to THIS placement (see TaskMembership). */
    private val onMembershipRunClick: (TaskDisplayItem) -> Unit = {},
    /** Symlink row's delete button — removes only this pointer, never the real task. */
    private val onSymlinkDelete:      (TaskDisplayItem) -> Unit = {},
    /** Hardlink row's delete button — removes only this one placement, never the real task or its other placements. */
    private val onMembershipDelete:   (TaskDisplayItem) -> Unit = {},
    /** Moon button: sleep the task (normal tabs) or wake it now (Sleep view). */
    private val onSleepClick:       (Task) -> Unit = {},
    /** Wake icon tapped: set / change the task's scheduled wake. */
    private val onWakeClick:        (Task) -> Unit = {},
    /** Wake icon held: show the wake's state. */
    private val onWakeLongClick:    (Task) -> Unit = {},
    private val showScheduleRank:   Boolean = false,
    private val isCompletedTab:     Boolean = false,
    /** Returns the expanded state for a group task id — used for rotation icon. */
    private val expandStateProvider: (String) -> Boolean = { true }
) : ListAdapter<TaskDisplayItem, TaskViewHolder>(DiffCallback()) {

    // ── Wake icon ─────────────────────────────────────────────────────────────
    /**
     * Ids of the tasks with an armed scheduled wake (or a preempt card waiting for an
     * answer). Their wake icon blinks and is tinted orange. Set by the WakeDelegate from
     * the wake table; rows are re-bound only when the set really changes.
     */
    var wakeArmedIds: Set<String> = emptySet()
        set(value) {
            if (field == value) return
            field = value
            notifyDataSetChanged()
        }

    // ── Sleep view (third tab in SLEEP mode) ──────────────────────────────────
    /**
     * Only meaningful on the third tab's adapter. When true the cards list sleeping
     * tasks: no run/complete/revert actions, a "wakes in …" countdown, and the
     * moon button wakes the task now.
     */
    var isSleepView: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            notifyDataSetChanged()      // every row's actions change, not just its data
        }

    // ── Wake view (third tab in WAKE mode) ────────────────────────────────────
    /**
     * Only meaningful on the third tab's adapter. When true the cards list tasks with an armed
     * wake: nothing to run / complete / revert / sleep from here (as in the Sleep view) and a
     * "Wake in …" status instead of the stat line. The task itself is not hidden anywhere — it is
     * also in Queue / Schedule.
     */
    var isWakeView: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            notifyDataSetChanged()      // every row's actions change, not just its data
        }

    /** The wake table by task id — the Wake view reads each row's due time and phase from it. */
    var wakeInfo: Map<String, TaskWake> = emptyMap()
        set(value) {
            if (field == value) return
            field = value
            if (isWakeView) notifyDataSetChanged()
        }

    // ── Wait view (third tab in WAIT mode) ────────────────────────────────────
    /**
     * Only meaningful on the third tab's adapter. When true the cards list tasks
     * waiting for a group-semaphore slot: no run / revert / sleep, a "Waiting · #n"
     * status instead of the stat line, and only Mark done (plus the usual long-press
     * Edit / Delete, where a task can also be moved to another group).
     */
    var isWaitView: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            notifyDataSetChanged()      // every row's actions change, not just its data
        }

    // ── Running / notice state ────────────────────────────────────────────────
    // Placement-aware, not a bare task id — see TaskInstanceRef's KDoc. A
    // real task and a hardlink/symlink of it can both be on screen at once;
    // matching by bare id used to light up every row sharing that id as
    // "running" simultaneously, instead of just the one actually selected.
    internal var runningInstance:    TaskInstanceRef? = null
    // Current notice state — used by buildNoticeSegments to render live progress.
    // Updated via setNoticeState() called from MainActivity's noticePhase observer.
    internal var noticeTaskId:       String?      = null
    internal var currentNoticePhase: NoticePhase  = NoticePhase.Idle
    // Persists the last non-Idle phase per task so segments stay filled
    // after pause or cancel (instead of resetting to empty track).
    // Keyed by task.id; entries survive the run until overwritten by a new
    // non-Idle phase (i.e. the next run naturally replaces stale progress).
    internal val persistedPhaseByTask = mutableMapOf<String, NoticePhase>()

    // ── UI Customization state ────────────────────────────────────────────────
    /**
     * When true, hides non-essential EEVDF stats (VRT, VDL, RS, Runs, TRT) to
     * save space in floating / PiP window mode.
     */
    var hideNonEssentialStats: Boolean = false
        internal set

    /**
     * When true, non-selected cards collapse rows 0 (progress bars), 1 (TRT/time
     * slice), and 2 (VRT/VDL/RS/Runs). The running task and the user-tapped task
     * are always considered "selected" and show all rows.
     */
    var simpleModeEnabled: Boolean = false
        internal set

    /**
     * When true, VRT/VDL use SI float suffixes, Runs uses SI integer (no ".00"),
     * and TRT shows only the 2 most-significant non-zero time units.
     * RS, quota, DL/RT badges, and priority are intentionally untouched.
     */
    var unitFormatEnabled: Boolean = false
        internal set

    /**
     * The placement of the card the user last tapped while simple mode is
     * active. null means no explicit tap selection — only the running task
     * is expanded. Placement-aware for the same reason [runningInstance] is.
     */
    internal var selectedInstance: TaskInstanceRef? = null

    // ── Public API ────────────────────────────────────────────────────────────

    /**
     * Apply a new compact-mode configuration and trigger a full rebind so all
     * visible items reflect it immediately. Padding/margin scale is no longer
     * adapter-tracked state — CardScale.applyCardScale reads the live
     * LayoutTokenPrefs directly at bind time, the same way the shared card-view
     * components (CardDensity) and the timer/alarm cards (DisplayScaleDelegate)
     * already do, so a single shared "scale" int here can't represent padding
     * and margin moving independently, which they now do.
     *
     * ALWAYS rebinds now, not only when [compact] itself changes. Found and
     * fixed as a direct consequence of the above: since padding/margin are no
     * longer tracked here, this adapter has no local way to know whether
     * either one changed since the last call — only that [compact] did or
     * didn't. Before this fix, adjusting a scale slider on the Layout demo
     * page correctly updated that page instantly, but the main task list
     * only picked it up after a full app restart, because nothing ever told
     * its already-bound rows to rebind. This function already runs on every
     * `onResume` (not a hot path), so an unconditional rebind here is cheap —
     * the cost this guarded against no longer applies once the thing being
     * guarded no longer changes state this class can observe.
     */
    fun setCompactMode(compact: Boolean) {
        hideNonEssentialStats = compact
        notifyDataSetChanged()
    }

    /**
     * Enable or disable Simple Mode. Clears any explicit tap-selection so the
     * list starts fresh with only the running task expanded.
     */
    fun setSimpleMode(enabled: Boolean) {
        if (enabled == simpleModeEnabled) return
        simpleModeEnabled = enabled
        if (!enabled) selectedInstance = null   // reset tap selection when turning off
        notifyDataSetChanged()
    }

    /** Toggle Unit Format — rebinds only when the value actually changes. */
    fun setUnitFormat(enabled: Boolean) {
        if (enabled == unitFormatEnabled) return
        unitFormatEnabled = enabled
        notifyDataSetChanged()
    }

    /**
     * Mark [ref] as the user-selected placement in Simple Mode (tapped).
     * Passing null deselects. The old selected card is also refreshed.
     */
    fun setSelectedTask(ref: TaskInstanceRef?) {
        if (ref == selectedInstance) {
            // Tap same card again → deselect (collapse it back)
            val old = selectedInstance
            selectedInstance = null
            notifyItemChanged(positionOf(old))
        } else {
            val old = selectedInstance
            selectedInstance = ref
            notifyItemChanged(positionOf(old))
            notifyItemChanged(positionOf(ref))
        }
    }

    fun setRunningTask(ref: TaskInstanceRef?) {
        val old = runningInstance
        runningInstance = ref
        if (simpleModeEnabled) {
            // In simple mode both old and new running cards need a full rebind
            // so their expanded/collapsed state updates immediately.
            notifyItemChanged(positionOf(old))
            notifyItemChanged(positionOf(ref))
        } else {
            notifyDataSetChanged()
        }
    }

    /**
     * Updates the active notice phase so [buildNoticeSegments] can render live
     * progress.  Call this from MainActivity's noticePhase observer on every
     * phase change (including per-second Wait ticks).
     *
     * Triggers a targeted rebind of the notice task card so the segmented bar
     * redraws without rebinding the whole list.
     */
    fun setNoticeState(taskId: String?, phase: NoticePhase) {
        val oldTaskId = noticeTaskId
        val oldPhase  = currentNoticePhase
        noticeTaskId       = taskId
        currentNoticePhase = phase

        // Persist Execute / Wait / Expired phases so buildNoticeSegments can show
        // the last frozen progress after a pause, cancel, or while Delay is running.
        // Delay is explicitly excluded: its ticks must NOT overwrite the prior
        // Execute/Wait snapshot — that snapshot is the fallback the Delay branch
        // in buildNoticeSegments reads to keep segments visible during the countdown.
        // Idle is excluded for the same reason (phase reset should not erase history).
        if (taskId != null
            && phase !is NoticePhase.Idle
            && phase !is NoticePhase.Delay) {
            persistedPhaseByTask[taskId] = phase
        }

        // When the active notice task changes, fully rebind the OLD task card so
        // its bar resets — stale progress from a different run should not linger.
        if (oldTaskId != null && oldTaskId != taskId) {
            persistedPhaseByTask.remove(oldTaskId)
            notifyItemChanged(positionOf(oldTaskId))
        }

        // Decide whether to do a FULL rebind or a lightweight FILL-ONLY update.
        //
        // FULL rebind (null payload) is needed when:
        //   • the task itself changed (different id)
        //   • the phase TYPE changed (e.g. Execute → Wait, Wait → Execute)
        //     because the active segment index shifts and may change colour
        //
        // FILL-ONLY (PAYLOAD_NOTICE_TICK) is sufficient when:
        //   • same task, same phase type — only the fill level inside the
        //     active segment changed (a Wait or Delay second elapsed)
        //   This path calls updateNoticeSegmentFills which mutates ClipDrawable
        //   levels in-place without touching the view hierarchy → no flicker.
        val sameTask = (taskId == oldTaskId)
        val sameType = when {
            phase is NoticePhase.Wait  && oldPhase is NoticePhase.Wait  -> true
            phase is NoticePhase.Delay && oldPhase is NoticePhase.Delay -> true
            else -> false
        }
        if (sameTask && sameType) {
            notifyItemChanged(positionOf(taskId), PAYLOAD_NOTICE_TICK)
        } else {
            notifyItemChanged(positionOf(taskId))
        }
    }

    // ── Adapter internals ─────────────────────────────────────────────────────

    /** Helper: find the adapter position for a task id, or -1. */
    internal fun positionOf(taskId: String?): Int {
        if (taskId == null) return -1
        for (i in 0 until itemCount) {
            if (getItem(i).task.id == taskId) return i
        }
        return -1
    }

    /**
     * Overload for running/selected-instance lookups specifically — matches
     * the EXACT placement ([TaskInstanceRef.matchesInstance]), not just the
     * task id, so a rebind targets the one row actually meant, not
     * whichever row sharing that task id happens to come first.
     */
    internal fun positionOf(ref: TaskInstanceRef?): Int {
        if (ref == null) return -1
        for (i in 0 until itemCount) {
            if (getItem(i).matchesInstance(ref)) return i
        }
        return -1
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): TaskViewHolder {
        // The card is built from assets/cards/task.card.yaml (it was item_task.xml); the gap round it is the list's.
        val builder = TaskCardHost.builder(parent.context)
        val gap = TaskCardStyler.gapPx(parent.context)
        val card = builder.build(parent.context)
        card.layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            .apply {
                // Start and end, not left and right: the list sets the start margin per row (its depth), and a left/right pair
                // would lose the right margin when it does.
                topMargin = gap; bottomMargin = gap; marginStart = gap; marginEnd = gap
            }
        return TaskViewHolder(card)
    }

    override fun onBindViewHolder(holder: TaskViewHolder, position: Int) {
        val item  = getItem(position)
        val task  = item.task
        val isRunning = item.matchesInstance(runningInstance)
        // Sampled ONCE for this row and threaded through every DL/RT/quota read
        // below — not re-read per pill — so a single row's three time-dependent
        // pills can never disagree about what "now" is (kernel rule 1).
        val nowMs = System.currentTimeMillis()

        // ── Depth indentation ─────────────────────────────────────────────────
        val density = holder.itemView.context.resources.displayMetrics.density
        val params  = holder.itemView.layoutParams as RecyclerView.LayoutParams
        val ctx     = holder.itemView.context
        params.marginStart = TaskCardStyler.gapPx(ctx) + TaskCardStyler.indentPx(ctx, item.depth)
        holder.itemView.layoutParams = params

        // ── UI Customization: card height scale ───────────────────────────────
        applyCardScale(holder, density)

        // ── Common fields ──────────────────────────────────────────────────────
        // Symlinks are pure pointers: always show the target's live name, with
        // a small arrow prefix so they read as shortcuts, not real entries.
        holder.tvName.text     = if (item.symlinkId != null) "\u21A6 ${task.name}" else task.name
        // Broken link (target deleted — see TaskLink doc comment): dim the
        // whole row so it visually reads as inert. Reset for every other row
        // since views are recycled.
        holder.itemView.alpha = if (item.isBrokenLink) 0.5f else 1f
        bindPriorityLabel(holder.tvPriority, task, priorityColor(holder, task))
        // Membership (hardlink) rows show THIS placement's own vrt/vdl — see
        // TaskDisplayItem.displayVruntime's doc comment for why these live as
        // separate cosmetic fields rather than ever being written onto `task`
        // itself: task.vruntime must stay the real row's true value so it's
        // always safe to seed as the running task and persist unmodified.
        val displayVrt = item.displayVruntime        ?: task.vruntime
        val displayVdl = item.displayVirtualDeadline  ?: task.virtualDeadline
        holder.tvVruntime.text  = "VRT: ${fmtFloat(displayVrt)}"
        holder.tvVdeadline.text = "VDL: ${fmtFloat(displayVdl)}"

        // Links feature: square R/H/S badge, only shown when a link
        // relationship genuinely exists. H/S mark the link row itself;
        // R marks the real row when it's targeted by a link elsewhere.
        when {
            item.membershipId != null -> {
                holder.tvLinkBadge.text = "H"
                holder.tvLinkBadge.visibility = View.VISIBLE
                applyPillColor(holder.tvLinkBadge, holder.itemView.context, R.color.linkBadgeHardlink)
            }
            item.symlinkId != null -> {
                holder.tvLinkBadge.text = "S"
                holder.tvLinkBadge.visibility = View.VISIBLE
                applyPillColor(holder.tvLinkBadge, holder.itemView.context, R.color.linkBadgeSymlink)
            }
            item.isLinkedElsewhere -> {
                holder.tvLinkBadge.text = "R"
                holder.tvLinkBadge.visibility = View.VISIBLE
                applyPillColor(holder.tvLinkBadge, holder.itemView.context, R.color.linkBadgeReal)
            }
            else -> holder.tvLinkBadge.visibility = View.GONE
        }
        val pinned = task.pinnedShare != null
        holder.tvCpuShare.text = "RS: ${"%.1f".format(item.cpuShare)}"
        holder.tvCpuShare.setTextColor(
            if (pinned) androidx.core.content.ContextCompat.getColor(holder.itemView.context, R.color.pinActive)
            else        androidx.core.content.ContextCompat.getColor(holder.itemView.context, R.color.pinInactive)
        )

        // ── Group vs leaf rendering ────────────────────────────────────────────
        if (task.isGroup) {
            // Group header row
            holder.tvCategory.text  = buildIdentityLine(item.childGroupCount, item.childTaskCount, item.waitingCount, task.identity)
            holder.tvTimeSlice.text = "TRT: ${fmtDur(task.totalRunTime)}"
            // Groups show their Relative Lag rank here instead of VRT (the metrics row
            // below still shows the raw VRT). null = no other group at this level → "RL: —".
            val rl = item.relativeLag
            holder.tvRemaining.text = if (rl == null) "RL: —" else "RL: ${formatRelativeLag(rl)}"
            setTimeInfoColor(holder, when {
                rl == null -> R.color.app_text_label
                rl > 0     -> R.color.relativeLagBehind
                rl < 0     -> R.color.relativeLagAhead
                else       -> R.color.app_text_label
            })
            holder.tvRunCount.text  = "Runs: ${fmtInt(task.runCount)}"
            holder.progressBar.visibility    = View.GONE
            holder.progressNotice.visibility = View.GONE  // fix: hide notice bar on recycled group ViewHolders
            holder.btnRun.visibility         = View.GONE
            holder.btnComplete.visibility    = View.GONE
            holder.btnResetSlice.visibility  = View.GONE
            holder.btnRevert.visibility      = View.GONE
            holder.btnGroupToggle.visibility = View.VISIBLE
            if (item.symlinkId != null) {
                // A symlinked GROUP is a single pointer row — its target's real
                // children are never rendered nested under it (see
                // ListBuilderDelegate: link rows are leaf entries only, no
                // recursion). Toggling this row's arrow must never silently
                // flip the REAL group's expand state elsewhere, so it also
                // navigates instead of expanding in place.
                holder.btnGroupToggle.rotation = 0f
                holder.btnGroupToggle.setOnClickListener { onSymlinkNavigate(item) }
                holder.btnGroupToggle.setOnLongClickListener { true }
            } else {
                // Rotate play icon: 180° = pointing down (expanded), 0° = pointing right (collapsed)
                holder.btnGroupToggle.rotation = if (expandStateProvider(task.id)) 180f else 0f
                holder.btnGroupToggle.setOnClickListener { onGroupToggle(item) }
                holder.btnGroupToggle.setOnLongClickListener { onGroupToggleDeep(task); true }
            }
        } else {
            // Leaf task row
            holder.tvCategory.text  = buildIdentityLine(item.childGroupCount, item.childTaskCount, item.waitingCount, task.identity)
            holder.tvTimeSlice.text = "TRT: ${fmtDur(task.totalRunTime)}"
            holder.tvRemaining.text = task.remainingDisplay
            setTimeInfoColor(holder, R.color.app_text_label)   // views are recycled: undo a group's RL colour
            holder.tvRunCount.text  = "Runs: ${fmtInt(task.runCount)}"
            holder.btnGroupToggle.visibility = View.GONE  // fix: hide group toggle on recycled leaf ViewHolders
            // NOTIFICATION tasks: show segmented bar (execute=blue, wait=green) with live fill.
            // All other types: show the standard single-colour progress bar.
            if (task.taskType == "NOTIFICATION") {
                holder.progressBar.visibility    = View.GONE
                holder.progressNotice.visibility = View.VISIBLE
                buildNoticeSegments(holder.progressNotice, task)
            } else {
                holder.progressBar.visibility    = View.VISIBLE
                holder.progressBar.progress      = task.progressPercent
                holder.progressNotice.visibility = View.GONE
            }
            if (isCompletedTab) {
                // Completed tab: show only Revert + Delete, hide all active-only actions
                holder.btnRevert.visibility     = View.VISIBLE
                holder.btnRun.visibility        = View.GONE
                holder.btnComplete.visibility   = View.GONE
                holder.btnResetSlice.visibility = View.GONE
                holder.btnRevert.setOnClickListener { onRevertClick(task) }
            } else if (item.symlinkId != null) {
                // Symlink row: pure pointer. No complete/reset from here — those
                // are the real task's own actions at its real location. Tapping
                // the timer icon navigates there instead of running anything.
                // A BROKEN link (target deleted — see TaskLink doc comment) has
                // nowhere to navigate to, so the button is disabled entirely
                // rather than routing into a synthetic placeholder id.
                holder.btnRun.visibility         = View.VISIBLE
                holder.btnComplete.visibility    = View.GONE
                holder.btnResetSlice.visibility  = View.GONE
                if (item.isBrokenLink) {
                    holder.btnRun.isEnabled = false
                    holder.btnRun.alpha     = 0.4f
                    holder.btnRun.setOnClickListener(null)
                } else {
                    holder.btnRun.isEnabled = true
                    holder.btnRun.alpha     = 1f
                    holder.btnRun.setOnClickListener { onSymlinkNavigate(item) }
                }
            } else if (item.membershipId != null) {
                // Hardlink placement row: a real, complete task here — full
                // action set — but runtime/vruntime must credit THIS placement,
                // so btnRun goes through onMembershipRunClick, not onRunClick.
                holder.btnRun.visibility         = View.VISIBLE
                holder.btnComplete.visibility    = View.VISIBLE
                holder.btnResetSlice.visibility  =
                    if (task.remainingSeconds < task.timeSliceSeconds) View.VISIBLE else View.GONE
                holder.btnRun.setOnClickListener        { onMembershipRunClick(item) }
                holder.btnComplete.setOnClickListener   { onCompleteClick(task) }
                holder.btnResetSlice.setOnClickListener { onResetSliceClick(task) }
            } else {
                // Active / schedule tabs
                holder.btnRevert.visibility      = View.GONE
                holder.btnRun.visibility         = View.VISIBLE
                holder.btnComplete.visibility    = View.VISIBLE
                // Show reset button only when the slice has been partially consumed
                holder.btnResetSlice.visibility  =
                    if (task.remainingSeconds < task.timeSliceSeconds) View.VISIBLE else View.GONE
                holder.btnRun.setOnClickListener        { onRunClick(item) }
                holder.btnComplete.setOnClickListener   { onCompleteClick(task) }
                holder.btnResetSlice.setOnClickListener { onResetSliceClick(task) }
            }
        }

        // ── Sleep (moon) button + Sleep-view overrides ─────────────────────────
        bindSleepButton(holder, item)

        // Button visibility for this bind is now final — safe to compute gaps.
        applyColumnGap(holder, density)

        // ── Schedule / queue rank — shown for DL-active or RT-active tasks at rank #1 ──
        val isRtActive = item.isRtActive
        if ((item.isDlActive || isRtActive) && !task.isGroup && item.queueNumber == "1") {
            holder.tvRank.visibility = View.VISIBLE
            holder.tvRank.text = "#1"
            holder.tvRank.setTextColor(androidx.core.content.ContextCompat.getColor(
                holder.itemView.context,
                if (item.isDlActive) R.color.rankDl else R.color.rankRt
            ))
        } else {
            holder.tvRank.visibility = View.GONE
        }

        // ── Running state ──────────────────────────────────────────────────────
        holder.viewRunning.visibility = if (isRunning) View.VISIBLE else View.INVISIBLE

        // ── DL budget pill (no emojis, amber / grey) ───────────────────────────
        if (task.isDlConfigured) {
            holder.tvDlStatus.visibility = View.VISIBLE
            val dlActive = task.isDlBudgetActive(nowMs)
            holder.tvDlStatus.text = if (dlActive) {
                formatDlDuration(task.dlRuntimeRemainingSeconds(nowMs))
            } else {
                val periodRem = task.dlPeriodRemainingSeconds(nowMs)
                if (periodRem > 0) formatDlDuration(periodRem) else "done"
            }
            applyPillColor(holder.tvDlStatus, holder.itemView.context,
                if (dlActive) R.color.pillDlActive else R.color.pillInactive)
        } else if (item.isDlHoistedByDescendant) {
            // A group with no deadline of its own, hoisted because a descendant is DL-active.
            holder.tvDlStatus.visibility = View.VISIBLE
            holder.tvDlStatus.text = "DL ↑"
            applyPillColor(holder.tvDlStatus, holder.itemView.context, R.color.pillDlHoisted)
        } else {
            holder.tvDlStatus.visibility = View.GONE
        }

        // ── RT window pill (green = active, grey = pending / inactive) ─────────
        if (task.isRtConfigured) {
            holder.tvRtStatus.visibility = View.VISIBLE
            val rtWindowActive = RtScheduler.isRtWindowActive(task, nowMs)
            if (rtWindowActive) {
                val secsLeft = RtScheduler.nextDeactivationMs(task, nowMs) / 1_000L
                holder.tvRtStatus.text = "RT · ${formatDlDuration(secsLeft)}"
                applyPillColor(holder.tvRtStatus, holder.itemView.context, R.color.pillRtActive)
            } else {
                val secsUntil = RtScheduler.nextActivationMs(task, nowMs) / 1_000L
                holder.tvRtStatus.text = if (secsUntil < Long.MAX_VALUE / 1_000L)
                    "RT in ${formatDlDuration(secsUntil)}" else "RT · off"
                applyPillColor(holder.tvRtStatus, holder.itemView.context, R.color.pillInactive)
            }
        } else if (item.isRtHoistedByDescendant) {
            holder.tvRtStatus.visibility = View.VISIBLE
            holder.tvRtStatus.text = "RT ↑"
            applyPillColor(holder.tvRtStatus, holder.itemView.context, R.color.pillRtHoisted)
        } else {
            holder.tvRtStatus.visibility = View.GONE
        }

        // ── Quota display ──────────────────────────────────────────────────────
        val quotaExceeded = item.effectiveQuotaExceeded
        val quotaWarning  = item.effectiveQuotaWarning
        if (task.isQuotaEnabled) {
            val remaining = task.quotaRemainingSeconds(nowMs)
            holder.tvQuotaRemaining.visibility = View.VISIBLE
            holder.tvQuotaRemaining.text = when {
                quotaExceeded -> "-${formatQuota(task.quotaOverflowSeconds(nowMs))}"
                else          -> "+${formatQuota(remaining)}"
            }
            holder.tvQuotaRemaining.setTextColor(
                androidx.core.content.ContextCompat.getColor(
                    holder.itemView.context,
                    when {
                        quotaExceeded -> R.color.quotaTextExceeded
                        quotaWarning  -> R.color.quotaTextWarning
                        else          -> R.color.quotaTextNormal
                    }
                )
            )
            // Quota progress bar
            holder.progressQuota.visibility = View.VISIBLE
            holder.progressQuota.progress   = task.quotaProgressPercent(nowMs)
            val quotaBarColor = androidx.core.content.ContextCompat.getColor(
                holder.itemView.context,
                when {
                    quotaExceeded -> R.color.quotaBarExceeded
                    quotaWarning  -> R.color.quotaBarWarning
                    else          -> R.color.quotaBarNormal
                }
            )
            holder.progressQuota.progressTintList =
                android.content.res.ColorStateList.valueOf(quotaBarColor)
            // Tighten gap when both bars are showing; restore normal spacing when alone
            setQuotaBarTopMargin(holder, bothBarsVisible = holder.progressBar.visibility == View.VISIBLE || holder.progressNotice.visibility == View.VISIBLE)
        } else {
            holder.tvQuotaRemaining.visibility = View.GONE
            holder.progressQuota.visibility    = View.GONE
        }

        // ── UI Customization: hide non-essential stats in compact / floating mode ──
        applyCompactMode(holder, hideNonEssentialStats)

        // ── UI Customization: simple mode — collapse rows on non-selected cards ──
        val isSelected = item.matchesInstance(selectedInstance) || isRunning
        applySimpleMode(holder, simpleModeEnabled, isSelected, hideNonEssentialStats)

        // ── Card highlight ─────────────────────────────────────────────────────
        val isDlActive = task.isDlBudgetActive(nowMs)
        // The card's surface and lift: the state's color (running, deadline, quota, group) over the look's own surface.
        TaskCardStyler.paint(
            holder.card,
            when {
                isRunning  -> 12f
                isDlActive -> 8f
                isRtActive -> 7f
                else       -> 4f
            },
            when {
                isRunning         -> R.color.cardStateRunning
                item.isJumpHighlighted -> R.color.cardStateJumpHighlight
                isDlActive        -> R.color.cardStateDl
                isRtActive        -> R.color.cardStateRt
                quotaExceeded     -> R.color.cardStateQuotaExceeded
                quotaWarning      -> R.color.cardStateQuotaWarning
                task.isGroup      -> R.color.cardStateGroup
                else              -> null
            },
        )

        // In simple mode a card tap expands/collapses it; forward to caller too.
        holder.card.setOnClickListener {
            if (simpleModeEnabled) setSelectedTask(TaskInstanceRef.of(item))
            onTaskClick(task)
        }
        // Link rows never edit/delete the real underlying task from here — a
        // symlink has no config of its own to edit, and "delete" on ANY link
        // row must remove only that one pointer/placement, never cascade into
        // deleting the real task everywhere else it lives.
        when {
            item.symlinkId != null -> {
                holder.card.setOnLongClickListener { true }   // no-op: nothing of its own to edit
                holder.btnDelete.setOnClickListener { onSymlinkDelete(item) }
            }
            item.membershipId != null -> {
                holder.card.setOnLongClickListener {   // shared config IS editable
                    onMembershipLongClick?.invoke(item) ?: onTaskLongClick(task); true
                }
                holder.btnDelete.setOnClickListener { onMembershipDelete(item) }
            }
            else -> {
                holder.card.setOnLongClickListener { onTaskLongClick(task); true }
                holder.btnDelete.setOnClickListener { onDeleteClick(task) }
            }
        }
    }

    override fun onBindViewHolder(
        holder: TaskViewHolder, position: Int, payloads: MutableList<Any>
    ) {
        when {
            payloads.any { it == PAYLOAD_NOTICE_TICK } -> {
                val item = getItem(position) ?: return
                // Only repaint segment fill levels — no view creation/removal.
                // This prevents the flicker caused by removeAllViews()+addView()
                // on every Wait/Delay tick while the card structure is unchanged.
                updateNoticeSegmentFills(holder.progressNotice, item.task)
            }
            else -> super.onBindViewHolder(holder, position, payloads)
        }
    }

    /** Writes the current times into a row that is on the screen (once a second). A row on its way out has no position and is left alone. */
    fun refreshTimes(holder: TaskViewHolder) {
        val position = holder.bindingAdapterPosition
        if (position !in 0 until itemCount) return
        val item = getItem(position)
        bindQuotaOnly(holder, item)
        if (isCompletedTab && isSleepView) bindSleepCountdown(holder, item)
        if (isCompletedTab && isWaitView)  bindWaitInfo(holder, item)
        if (isCompletedTab && isWakeView)  bindWakeInfo(holder, item)
    }

    // ── Sleep button ─────────────────────────────────────────────────────────

    /**
     * Moon button + Sleep-view overrides. Runs after the group/leaf blocks so it
     * has the last word on visibility.
     *
     *  • Sleep view — rows are read-only apart from the moon (wake now) and delete:
     *    run / complete / reset / revert / group toggle are hidden, and the remaining
     *    time replaces the stat line. Only a task whose OWN sleep is active gets the
     *    moon; a child shown beneath a sleeping group has nothing of its own to wake.
     *  • Completed view — no moon.
     *  • Normal tabs — the moon on real rows only. Symlink / hardlink placement rows
     *    are pointers to a task that lives elsewhere, so sleeping from one would be
     *    ambiguous; they offer no moon.
     */
    /**
     * The wake icon: leaf tasks on the Queue / Schedule tabs only (not groups, links,
     * hardlink placements or the third tab). Orange and blinking while a wake is armed.
     * Set on EVERY bind, never assumed — a recycled holder may have been blinking.
     */
    private fun bindWakeButton(holder: TaskViewHolder, item: TaskDisplayItem) {
        val task = item.task
        val btn  = holder.btnWake
        (btn.getTag(R.id.btnWake) as? android.animation.ObjectAnimator)?.cancel()
        btn.setTag(R.id.btnWake, null)
        btn.alpha = 1f

        val eligible = !isCompletedTab && item.symlinkId == null && item.membershipId == null && !task.isGroup
        if (!eligible) {
            btn.visibility = View.GONE
            btn.setOnClickListener(null)
            btn.setOnLongClickListener(null)
            return
        }
        val armed = task.id in wakeArmedIds
        btn.visibility = View.VISIBLE
        btn.imageTintList = android.content.res.ColorStateList.valueOf(
            androidx.core.content.ContextCompat.getColor(
                holder.itemView.context, if (armed) R.color.app_orange_nd else R.color.app_blue_nd))
        btn.contentDescription = if (armed) "Wake armed — hold for its state" else "Set wake"
        btn.setOnClickListener { onWakeClick(task) }
        btn.setOnLongClickListener { onWakeLongClick(task); true }
        if (armed) startWakeBlink(btn)
    }

    private fun startWakeBlink(btn: android.view.View) {
        if (btn.getTag(R.id.btnWake) != null) return          // already blinking
        val blink = android.animation.ObjectAnimator.ofFloat(btn, View.ALPHA, 1f, 0.25f).apply {
            duration    = 700L
            repeatMode  = android.animation.ValueAnimator.REVERSE
            repeatCount = android.animation.ValueAnimator.INFINITE
            start()
        }
        btn.setTag(R.id.btnWake, blink)
    }

    private fun stopWakeBlink(holder: TaskViewHolder) {
        (holder.btnWake.getTag(R.id.btnWake) as? android.animation.ObjectAnimator)?.cancel()
        holder.btnWake.setTag(R.id.btnWake, null)
        holder.btnWake.alpha = 1f
    }

    override fun onViewRecycled(holder: TaskViewHolder) {
        stopWakeBlink(holder)
        super.onViewRecycled(holder)
    }

    override fun onViewAttachedToWindow(holder: TaskViewHolder) {
        super.onViewAttachedToWindow(holder)
        // A row scrolled back into view is re-attached WITHOUT a re-bind, so the blink that
        // onViewDetachedFromWindow stopped has to be restarted here.
        val pos = holder.bindingAdapterPosition
        if (pos != RecyclerView.NO_POSITION && holder.btnWake.visibility == View.VISIBLE &&
            getItem(pos).task.id in wakeArmedIds) startWakeBlink(holder.btnWake)
    }

    override fun onViewDetachedFromWindow(holder: TaskViewHolder) {
        stopWakeBlink(holder)      // an endless animator must not outlive its view's time on screen
        super.onViewDetachedFromWindow(holder)
    }

    private fun bindSleepButton(holder: TaskViewHolder, item: TaskDisplayItem) {
        val task = item.task
        bindWakeButton(holder, item)
        when {
            isCompletedTab && isSleepView -> {
                holder.btnRevert.visibility      = View.GONE
                holder.btnRun.visibility         = View.GONE
                holder.btnComplete.visibility    = View.GONE
                holder.btnResetSlice.visibility  = View.GONE
                holder.btnGroupToggle.visibility = View.GONE
                bindSleepCountdown(holder, item)
                if (task.isAsleep) {
                    holder.btnSleep.visibility = View.VISIBLE
                    holder.btnSleep.imageTintList = android.content.res.ColorStateList.valueOf(
                        androidx.core.content.ContextCompat.getColor(holder.itemView.context, R.color.app_orange_nd))
                    holder.btnSleep.contentDescription = "Wake now"
                    holder.btnSleep.setOnClickListener { onSleepClick(task) }
                } else {
                    holder.btnSleep.visibility = View.GONE
                    holder.btnSleep.setOnClickListener(null)
                }
            }
            isCompletedTab && isWakeView -> {
                // Listing only: nothing to run, revert, complete or sleep from here — the same as the
                // Sleep view. The usual long-press Edit / Delete still works.
                holder.btnRevert.visibility      = View.GONE
                holder.btnRun.visibility         = View.GONE
                holder.btnComplete.visibility    = View.GONE
                holder.btnResetSlice.visibility  = View.GONE
                holder.btnGroupToggle.visibility = View.GONE
                holder.btnSleep.visibility       = View.GONE
                holder.btnSleep.setOnClickListener(null)
                bindWakeInfo(holder, item)
            }
            isCompletedTab && isWaitView -> {
                // A waiting task is not in the scheduler's pool: nothing to run, revert or
                // sleep. Mark done is the one action that makes sense for a leaf; Edit /
                // Delete (move to another group) come from the long-press detail.
                holder.btnRevert.visibility      = View.GONE
                holder.btnRun.visibility         = View.GONE
                holder.btnResetSlice.visibility  = View.GONE
                holder.btnGroupToggle.visibility = View.GONE
                holder.btnSleep.visibility       = View.GONE
                holder.btnSleep.setOnClickListener(null)
                if (task.isGroup) {
                    holder.btnComplete.visibility = View.GONE
                } else {
                    holder.btnComplete.visibility = View.VISIBLE
                    holder.btnComplete.setOnClickListener { onCompleteClick(task) }
                }
                bindWaitInfo(holder, item)
            }
            isCompletedTab || item.symlinkId != null || item.membershipId != null -> {
                holder.btnSleep.visibility = View.GONE
                holder.btnSleep.setOnClickListener(null)
            }
            else -> {
                holder.btnSleep.visibility = View.VISIBLE
                holder.btnSleep.imageTintList = android.content.res.ColorStateList.valueOf(
                    androidx.core.content.ContextCompat.getColor(holder.itemView.context, R.color.app_blue_nd))
                holder.btnSleep.contentDescription = "Sleep"
                holder.btnSleep.setOnClickListener { onSleepClick(task) }
            }
        }
    }

    /** Sets the colour of the right-hand time-info text ([TaskViewHolder.tvRemaining]) — set on EVERY bind, never assumed. */
    private fun setTimeInfoColor(holder: TaskViewHolder, colorRes: Int) =
        holder.tvRemaining.setTextColor(androidx.core.content.ContextCompat.getColor(holder.itemView.context, colorRes))

    /** "Wakes in 1h 20m" on the stat line of a sleeping row; a group's children say they sleep with the group. */
    private fun bindSleepCountdown(holder: TaskViewHolder, item: TaskDisplayItem) {
        val task = item.task
        setTimeInfoColor(holder, R.color.app_text_label)   // overrides the text a group row just set, so also its RL colour
        holder.tvRemaining.text = if (task.isAsleep) {
            val left = ((task.sleepUntilEpoch - System.currentTimeMillis()) / 1_000L).coerceAtLeast(0L)
            "Wakes in ${formatQuota(left)}"
        } else {
            "Asleep with group"
        }
    }

    /**
     * The stat line of a Wake row, from the wake table: "Wake in 12m 30s" until it is due; once due, either the
     * preempt card is up ("Waiting for your answer") or the running task still outranks it.
     */
    private fun bindWakeInfo(holder: TaskViewHolder, item: TaskDisplayItem) {
        setTimeInfoColor(holder, R.color.app_text_label)   // overrides the text a group row just set, so also its RL colour
        val wake = wakeInfo[item.task.id]
        holder.tvRemaining.text = if (wake == null) {
            "Wake armed"
        } else if (wake.phase == TaskWake.PHASE_CARD) {
            "Waiting for your answer"
        } else {
            val left = ((wake.targetEpochMs - System.currentTimeMillis()) / 1_000L).coerceAtLeast(0L)
            if (left > 0L) "Wake in ${formatQuota(left)}" else "Due · waiting for the running task"
        }
    }

    /** "Waiting · #2" on the stat line of a waiting row; what a waiting group holds says it waits with the group. */
    private fun bindWaitInfo(holder: TaskViewHolder, item: TaskDisplayItem) {
        setTimeInfoColor(holder, R.color.app_text_label)   // overrides the text a group row just set, so also its RL colour
        holder.tvRemaining.text =
            if (item.waitPosition > 0) "Waiting · #${item.waitPosition}" else "Waiting with group"
    }

    // ── Category line builder ────────────────────────────────────────────────

    /**
     * Builds the identity row string shared by both group and leaf task cards.
     * Zero-value counts are omitted. The identity (`kind:id`) is always shown; a task
     * whose identity has not been assigned yet reads as plain "undefined".
     * Segments joined with " | ".
     *
     * G=2, T=5, process:101  →  "G: 2 | T: 5 | process:101"
     * G=0, T=3, user:102     →  "T: 3 | user:102"
     * G=2, T=5, W=4          →  "G: 2 | T: 5 | W: 4 | undefined"   (W = children waiting for a semaphore slot)
     * G=0, T=0, undefined:104 → "undefined:104"
     */
    private fun buildIdentityLine(groupCount: Int, taskCount: Int, waitingCount: Int, identity: String): String {
        val parts = mutableListOf<String>()
        if (groupCount > 0)     parts.add("G: $groupCount")
        if (taskCount  > 0)     parts.add("T: $taskCount")
        if (waitingCount > 0)   parts.add("W: $waitingCount")
        parts.add(IdentityRules.display(identity))
        return parts.joinToString(" | ")
    }

    // ── Payload constants ─────────────────────────────────────────────────────

    companion object {
        const val PAYLOAD_NOTICE_TICK = "notice_tick"
    }
}
