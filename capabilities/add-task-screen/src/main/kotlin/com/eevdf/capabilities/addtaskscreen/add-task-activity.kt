package com.eevdf.capabilities.addtaskscreen

import android.view.MenuItem
import androidx.activity.viewModels
import androidx.lifecycle.lifecycleScope
import com.eevdf.capabilities.designsystem.entities.EditVariant
import com.eevdf.capabilities.designsystem.output.CardThemePrefs
import com.eevdf.capabilities.designsystem.output.FormSheet
import com.eevdf.capabilities.designsystem.screens.MenuHandle
import com.eevdf.capabilities.designsystem.screens.MenuIcon
import com.eevdf.capabilities.designsystem.screens.ScreenActivity
import com.eevdf.capabilities.designsystem.screens.ChoiceHandle
import com.eevdf.capabilities.designsystem.screens.ScreenHandle
import com.eevdf.capabilities.designsystem.screens.SliderHandle
import com.eevdf.capabilities.designsystem.screens.ToggleHandle
import com.eevdf.capabilities.taskstorage.Task
import com.eevdf.capabilities.taskstorage.TaskRepository
import com.eevdf.capabilities.tasklistscreen.TaskViewModel
import com.eevdf.kernel.clock.Clock
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Add / Edit task. Two pages, chosen in Settings > Platform > Display > Theme > Variant: Isolated (the default,
 * `task-edit-isolated.screen.yaml`, filled in by isolated-section.kt) and Merged, described below. The merged screen is
 * `assets/screens/task-edit.screen.yaml` (seven cards, a bar with Cancel and Save, and an ACL
 * tab for hardlink placements); this class only fills the cards in and keeps what the person enters in [draft].
 *
 * Every card shows a short line of state; its icons open sheets (built with FormSheet) that edit [draft]. When a sheet
 * closes the cards redraw their lines. The sheets live in sibling files:
 *   • task-section.kt          — the name card's line, the description sheet
 *   • identity-section.kt      — kind sheet + the generated ID preview
 *   • group-section.kt         — parent group (PickerDialog) + what is inherited from it
 *   • type-section.kt          — group switch and the interrupt switch/slot (interrupt-section.kt holds the slot rows)
 *   • time-slice-section.kt    — time slice sheet
 *   • sleep-section.kt         — sleep sheet
 *   • config-section.kt        — run cycle sheet (task profile, notice delay/wait/repeat, resume type)
 *   • priority-section.kt      — priority slider line and pinned-share lock
 *   • load-factor-section.kt   — load factor sheet, inheriting
 *   • quota-section.kt / pinned-share-section.kt / semaphore-section.kt — the three sheets of the Limits card
 *   • scheduler-section.kt     — class choice and class settings sheets
 *   • wake-section.kt          — wake profile (talks over the bus)
 *   • save-handler.kt          — the checks and the write
 *   • acl-section.kt           — the ACL tab
 *   • task-input.kt            — parsing and checking typed text (plain Kotlin, unit-tested)
 *   • isolated-section.kt      — the Isolated page: draft <-> inline fields (the same draft, checks and Save)
 */
@AndroidEntryPoint
class AddTaskActivity : ScreenActivity() {

    /** Which page opens: the one picked in Settings > Platform > Display > Theme > Variant (Isolated until Merged is picked). */
    private val variant by lazy { CardThemePrefs.variant(this) }

    override val screenName: String get() = if (variant == EditVariant.MERGED) "task-edit" else "task-edit-isolated"

    internal val viewModel: TaskViewModel by viewModels()

    /** Kernel's single source of "now" — injected the same way [bus] is elsewhere in the app (kernel rule 1). */
    @Inject lateinit var clock: Clock
    /** Kernel event bus — the wake profile is asked for and set through it, never through task-wake directly. */
    @Inject lateinit var bus: com.eevdf.kernel.eventbus.EventBus
    /** Direct repository access for the ACL tab (same approach as LinksActivity). */
    @Inject lateinit var repository: TaskRepository

    internal val draft = TaskDraft()
    internal lateinit var screen: ScreenHandle

    /** Set on the isolated page (see isolated-section.kt); null on the merged page, which uses the card handles below. */
    internal var form: IsolatedForm? = null

    // Card handles
    internal lateinit var taskCard: MenuHandle
    internal lateinit var timingCard: MenuHandle
    internal lateinit var priorityCard: SliderHandle
    internal lateinit var wakeCard: ChoiceHandle
    internal lateinit var loadCard: MenuHandle
    internal lateinit var limitsCard: MenuHandle
    internal lateinit var schedulerCard: ToggleHandle
    internal lateinit var slotsIcon: MenuIcon

    /** Non-null only when opened from a hardlink row (intent extra `membership_id`) — see acl-section.kt. */
    internal var aclTab: AclTab? = null

    internal var existingTaskId: String? = null
    internal var existingTask: Task? = null
    /** Groups a task may sit in (not the task itself), sorted by name. */
    internal var groups: List<Task> = emptyList()

    /** The number on screen for [TaskDraft.kind]; a preview, reserved only on Save. Null while looking up or when the pool is full. */
    internal var identityPreviewId: Int? = null
    /** True when the chosen kind has no free number left — Save is blocked. */
    internal var identityPoolFull = false

    /** The profile the task had when the screen opened (only a change is saved). */
    internal var loadedWakeProfile = WAKE_PROFILE_DEFAULT

    /** Epoch ms captured by RT Sync; 0 = not synced. Written to dlPeriodStartEpoch on save. */
    internal var pendingDlPeriodStartEpoch = 0L

    /** The sheet that is open now, if any (asynchronous results refresh it). */
    internal var openSheet: FormSheet.Handle? = null

    internal val prefs by lazy { getSharedPreferences("eevdf_prefs", MODE_PRIVATE) }
    internal val groupsEnabled get() = prefs.getBoolean("groups_enabled", false)

    override fun onScreen(screen: ScreenHandle) {
        this.screen = screen
        existingTaskId = intent.getStringExtra("task_id")
        supportActionBar?.title = if (existingTaskId != null) "Edit Task" else "Add New Task"

        if (variant == EditVariant.MERGED) {
            bindTaskCard()
            bindTimingCard()
            bindPriority()
            bindLoadCard()
            bindLimitsCard()
            bindSchedulerCard()
            bindWake()
        } else {
            bindIsolated()
        }
        screen.button("cancel").onClick { finish() }
        screen.button("save").onClick { saveTask() }
        setupAclSection()   // hides the tab bar unless the membership_id extra is there

        // activeTasks is observed here (not only at validation) so .value is filled the moment the screen opens and the
        // pinned share can be checked; it also re-checks if the task list changes while the form is open.
        viewModel.activeTasks.observe(this) { recalcWeightFromPinned() }
        observeGroups()
        viewModel.interruptTask.observe(this)  { openSheet?.refresh(); form?.sync?.invoke() }
        viewModel.interruptTaskB.observe(this) { openSheet?.refresh(); form?.sync?.invoke() }

        if (existingTaskId != null) loadExistingTask() else refreshIdentityId()
        refreshCards()
    }

    /** Opens a sheet; when it closes the cards redraw their lines. */
    internal fun sheet(content: FormSheet.Form.() -> Unit) {
        openSheet = FormSheet.show(this, onDismiss = { openSheet = null; refreshCards() }, content = content)
    }

    /** Redraws every card's line from [draft]. */
    internal fun refreshCards() {
        val isolated = form
        if (isolated != null) {
            showTaskLine()
            showPriorityLine()
            showWake()
            isolated.sync()
            return
        }
        showTaskLine()
        showTimingLine()
        showPriorityLine()
        showLoadLine()
        showLimitsLine()
        showSchedulerLine()
        showWake()
    }

    private fun loadExistingTask() {
        lifecycleScope.launch {
            // A direct query, so the form never relies on LiveData.value being filled on the first frame
            // (which used to make an edit save as a new task).
            val task = existingTaskId?.let { viewModel.getTaskById(it) } ?: return@launch
            existingTask = task
            populate(task)
        }
    }

    /** Copies [task] into [draft]; each section copies its own part. */
    private fun populate(task: Task) {
        populateTaskSection(task)
        populateIdentitySection(task)
        populateGroupSection(task)
        populateTimeSliceSection(task)
        populateSleepSection(task)
        populateRunCycleSection(task)
        populateInterruptSection(task)
        populatePrioritySection(task)
        populateLoadFactorSection(task)        // fetches the side table itself
        populateQuotaSection(task)
        populatePinnedShareSection(task)
        populateSemaphoreSection(task)
        populateWakeSection(task)              // asks over the bus
        populateSchedulerSection(task)
        refreshCards()
    }

    /** On the ACL tab the toolbar back arrow goes up one level first, then leaves the screen. */
    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (item.itemId == android.R.id.home && aclTab?.goUp() == true) return true
        return super.onOptionsItemSelected(item)
    }
}
