package com.eevdf.capabilities.forkscreen

import android.os.Bundle
import android.view.View
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.eevdf.capabilities.designsystem.output.FormField
import com.eevdf.capabilities.designsystem.output.FormPage
import com.eevdf.capabilities.designsystem.output.FormRows
import com.eevdf.capabilities.designsystem.output.LineKind
import com.eevdf.capabilities.grouppicker.output.PickerDialog
import com.eevdf.capabilities.taskstorage.ForkRepository
import com.eevdf.capabilities.taskstorage.ForkRules
import com.eevdf.capabilities.taskstorage.IdentityPoolFullException
import com.eevdf.capabilities.taskstorage.IdentityRules
import com.eevdf.capabilities.taskstorage.PickerDrill
import com.eevdf.capabilities.taskstorage.Task
import com.eevdf.capabilities.taskstorage.TaskFork
import com.eevdf.capabilities.taskstorage.TaskRepository
import com.google.android.material.button.MaterialButton
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * FORK: copy one task or group into a new sibling, the way Linux `fork()` copies a process.
 *
 * Opened from the add button's speed dial (MainActivity). The page is built in code by the design system's [FormPage], in the
 * saved look: a "Create a fork" card (a field that opens the list picker, a name field, a preview line, an error line and a
 * Create button) and a "Recent forks" card listing what has been made.
 *
 * The person picks ONE thing — any task or group, the one to copy. The copy always lands in the SAME group as
 * the original (a forked process starts in its parent's cgroup), so there is deliberately no "place inside"
 * picker. What is copied, reset and dropped is [ForkRules]' job; numbering, placement at the back of the group,
 * queueing behind a full semaphore and the "forked from" record are [ForkRepository]'s.
 */
@AndroidEntryPoint
class ForkActivity : AppCompatActivity() {

    @Inject lateinit var repository: TaskRepository
    @Inject lateinit var forks: ForkRepository

    private lateinit var page:          FormPage
    private lateinit var sourceField:   FormField
    private lateinit var name:          FormField
    private lateinit var tvForkPreview: TextView
    private lateinit var tvForkError:   TextView
    private lateinit var btnCreateFork: MaterialButton
    private lateinit var recent:        FormRows

    /** Every task and group, completed ones included — how the recent-forks list names things. */
    private var everyTask: List<Task> = emptyList()

    private var selectedSourceId: String? = null

    /** The name the box was last filled with for a source: a name the person typed is never overwritten. */
    private var lastSuggestedName = ""

    private val entries = ForkEntries()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        page = FormPage.build(this)
        setContentView(page.root)
        setSupportActionBar(page.toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        supportActionBar?.title = "Fork"

        val create = page.addCard(
            "Create a fork",
            info = "A new task or group made as a copy of the one you pick. It lands in the same group as the original, " +
                "as a forked process starts in its parent's group. Its settings are copied; its run history is not.",
        )
        sourceField   = create.pickerField("Fork of (any task or group)") { showSourcePicker() }
        name          = create.field("Name")
        tvForkPreview = create.line(LineKind.NOTE)
        tvForkError   = create.line(LineKind.ERROR)
        btnCreateFork = create.button("Create fork") { createFork() }
        recent        = page.addCard("Recent forks").rows("No forks yet.")

        repository.allTasks.observe(this) { tasks ->
            everyTask = tasks
            entries.setTasks(tasks)
            recent.setRows(entries.rows())
            refreshPreview()
        }
        forks.allForks.observe(this) { list ->
            entries.setForks(list)
            recent.setRows(entries.rows())
        }
        lifecycleScope.launch { forks.cleanUp() }      // forget the records of forks that were deleted
    }

    override fun onResume() {
        super.onResume()
        page.applyLook()
    }

    private fun showSourcePicker() {
        val dialog = PickerDialog().apply {
            title          = "Select what to fork"
            showNoneOption = false
            allGroups      = ForkRules.forkable(everyTask)   // any task or group that is not finished
            pathContext    = everyTask                       // so a repeated name can be told apart by where it is
            currentGroupId = selectedSourceId
            onGroupSelected = { chosen -> onSourcePicked(chosen) }
        }
        dialog.show(supportFragmentManager, "fork_source_picker")
    }

    private fun onSourcePicked(chosen: Task?) {
        selectedSourceId = chosen?.id
        sourceField.set(chosen?.let {
            PickerDrill.label(it, ForkRules.forkable(everyTask), everyTask.associateBy { t -> t.id })
        } ?: "")
        tvForkError.visibility = View.GONE
        if (chosen != null) {
            val typed = name.text
            // Suggest "name (fork)" — but never over a name the person has typed themselves.
            if (typed.isBlank() || typed == lastSuggestedName) {
                lastSuggestedName = ForkRules.defaultName(chosen.name)
                name.set(lastSuggestedName)
            }
        }
        refreshPreview()
    }

    /** "Will get process:205, forked from process:142 — placed in alice": what Create fork would do right now. */
    private fun refreshPreview() {
        val sourceId = selectedSourceId
        val source   = sourceId?.let { id -> everyTask.firstOrNull { it.id == id } }
        if (source == null) { tvForkPreview.visibility = View.GONE; return }

        val kind  = ForkRules.childKind(source.identity)
        val group = source.parentId?.let { pid -> everyTask.firstOrNull { it.id == pid }?.name } ?: "the top level"
        lifecycleScope.launch {
            val next = repository.nextIdentityId(kind, null)
            if (selectedSourceId != sourceId) return@launch     // another source was picked while this ran
            val will = if (next != null) IdentityRules.format(kind, next) else "no free ID left for ${kind.label}"
            tvForkPreview.text = "Will get  $will\n" +
                "Forked from  ${IdentityRules.display(source.identity)}\n" +
                "Placed in  $group  (the same group as the original)"
            tvForkPreview.visibility = View.VISIBLE
        }
    }

    private fun showError(message: String) {
        tvForkError.text = message
        tvForkError.visibility = View.VISIBLE
    }

    private fun createFork() {
        val sourceId = selectedSourceId
        if (sourceId == null) { showError("Pick the task or group to fork"); return }
        val forkName = name.text.trim()
        if (forkName.isEmpty()) { showError("Give the fork a name"); return }
        tvForkError.visibility = View.GONE

        btnCreateFork.isEnabled = false
        lifecycleScope.launch {
            try {
                val child = forks.fork(sourceId, forkName)
                if (child == null) {
                    showError("That task no longer exists")
                } else {
                    Toast.makeText(this@ForkActivity,
                        "Forked as ${IdentityRules.display(child.identity)}", Toast.LENGTH_SHORT).show()
                    selectedSourceId = null
                    lastSuggestedName = ""
                    sourceField.set("")
                    name.set("")
                    tvForkPreview.visibility = View.GONE
                }
            } catch (e: IdentityPoolFullException) {
                showError("No free ID left for ${e.kind.label}")
            } finally {
                btnCreateFork.isEnabled = true
            }
        }
    }

    /**
     * What the "Recent forks" card lists: each fork, newest first, with its identity, the identity of what it was forked
     * from and the group it sits in. Only forks whose task still exists are listed; a parent that is gone
     * reads "removed". Read-only: a fork is an ordinary task afterwards.
     */
    private class ForkEntries {

        private var forks: List<TaskFork> = emptyList()
        private var tasksById: Map<String, Task> = emptyMap()

        fun setForks(newForks: List<TaskFork>) { forks = newForks }
        fun setTasks(tasks: List<Task>)        { tasksById = tasks.associateBy { it.id } }

        fun rows(): List<FormRows.Row> = forks.filter { it.taskId in tasksById }.take(MAX_ROWS).map { fork ->
            val child  = tasksById.getValue(fork.taskId)
            val parent = tasksById[fork.parentTaskId]
            val from   = parent?.let { IdentityRules.display(it.identity) } ?: "removed"
            val group  = child.parentId?.let { tasksById[it]?.name } ?: "top level"
            FormRows.Row("${child.name}  ·  ${IdentityRules.display(child.identity)}", "forked from $from  ·  in $group")
        }

        private companion object { const val MAX_ROWS = 50 }
    }
}
