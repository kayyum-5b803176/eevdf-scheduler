package com.eevdf.capabilities.forkscreen

import android.widget.Toast
import androidx.lifecycle.lifecycleScope
import com.eevdf.capabilities.designsystem.screens.PanelRow
import com.eevdf.capabilities.designsystem.screens.ScreenActivity
import com.eevdf.capabilities.designsystem.screens.ScreenHandle
import com.eevdf.capabilities.grouppicker.output.PickerDialog
import com.eevdf.capabilities.taskstorage.ForkRepository
import com.eevdf.capabilities.taskstorage.ForkRules
import com.eevdf.capabilities.taskstorage.IdentityPoolFullException
import com.eevdf.capabilities.taskstorage.IdentityRules
import com.eevdf.capabilities.taskstorage.PickerDrill
import com.eevdf.capabilities.taskstorage.Task
import com.eevdf.capabilities.taskstorage.TaskFork
import com.eevdf.capabilities.taskstorage.TaskRepository
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * FORK: copy one task or group into a new sibling, the way Linux `fork()` copies a process.
 *
 * Opened from the add button's speed dial (MainActivity). The page is `assets/screens/fork.screen.yaml`, with the same frame as the
 * task edit and links pages: a Create tab (a card whose field opens the list picker, a name card, a preview card) and a Recent
 * tab listing what has been made, with Cancel and Create fork in the fixed bar. This class binds its data and actions only.
 *
 * The person picks ONE thing — any task or group, the one to copy. The copy always lands in the SAME group as
 * the original (a forked process starts in its parent's cgroup), so there is deliberately no "place inside"
 * picker. What is copied, reset and dropped is [ForkRules]' job; numbering, placement at the back of the group,
 * queueing behind a full semaphore and the "forked from" record are [ForkRepository]'s.
 */
@AndroidEntryPoint
class ForkActivity : ScreenActivity() {

    @Inject lateinit var repository: TaskRepository
    @Inject lateinit var forks: ForkRepository

    override val screenName = "fork"

    private lateinit var screen: ScreenHandle

    /** Every task and group, completed ones included — how the recent-forks list names things. */
    private var everyTask: List<Task> = emptyList()

    private var selectedSourceId: String? = null

    /** The name the box was last filled with for a source: a name the person typed is never overwritten. */
    private var lastSuggestedName = ""

    private val entries = ForkEntries()

    override fun onScreen(screen: ScreenHandle) {
        this.screen = screen
        screen.visible("preview", false)
        screen.pick("source").onTap { showSourcePicker() }
        screen.menu("name-card").entry.onChange { screen.menu("name-card").entry.error = null }
        screen.button("cancel").onClick { finish() }
        screen.button("create").onClick { createFork() }

        repository.allTasks.observe(this) { tasks ->
            everyTask = tasks
            entries.setTasks(tasks)
            showRecent()
            refreshPreview()
        }
        forks.allForks.observe(this) { list ->
            entries.setForks(list)
            showRecent()
        }
        lifecycleScope.launch { forks.cleanUp() }      // forget the records of forks that were deleted
    }

    private fun showRecent() = screen.panel("recent").rows(entries.rows(), "No forks yet.")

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
        screen.pick("source").text = chosen?.let {
            PickerDrill.label(it, ForkRules.forkable(everyTask), everyTask.associateBy { t -> t.id })
        } ?: ""
        screen.pick("source").error = null
        if (chosen != null) {
            val name = screen.menu("name-card").entry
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
        if (source == null) { screen.visible("preview", false); return }

        val kind  = ForkRules.childKind(source.identity)
        val group = source.parentId?.let { pid -> everyTask.firstOrNull { it.id == pid }?.name } ?: "the top level"
        lifecycleScope.launch {
            val next = repository.nextIdentityId(kind, null)
            if (selectedSourceId != sourceId) return@launch     // another source was picked while this ran
            val will = if (next != null) IdentityRules.format(kind, next) else "no free ID left for ${kind.label}"
            screen.value("preview").value = will
            screen.value("preview").note = "Forked from ${IdentityRules.display(source.identity)}\n" +
                "Placed in $group (the same group as the original)"
            screen.visible("preview", true)
        }
    }

    private fun createFork() {
        val name = screen.menu("name-card").entry
        screen.pick("source").error = null
        name.error = null
        val sourceId = selectedSourceId
        if (sourceId == null) { screen.pick("source").error = "Pick the task or group to fork"; return }
        val forkName = name.text.trim()
        if (forkName.isEmpty()) { name.error = "Give the fork a name"; return }

        screen.button("create").enabled = false
        lifecycleScope.launch {
            try {
                val child = forks.fork(sourceId, forkName)
                if (child == null) {
                    screen.pick("source").error = "That task no longer exists"
                } else {
                    Toast.makeText(this@ForkActivity,
                        "Forked as ${IdentityRules.display(child.identity)}", Toast.LENGTH_SHORT).show()
                    selectedSourceId = null
                    lastSuggestedName = ""
                    screen.pick("source").text = ""
                    name.set("")
                    screen.visible("preview", false)
                }
            } catch (e: IdentityPoolFullException) {
                screen.pick("source").error = "No free ID left for ${e.kind.label}"
            } finally {
                screen.button("create").enabled = true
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

        fun rows(): List<PanelRow> = forks.filter { it.taskId in tasksById }.take(MAX_ROWS).map { fork ->
            val child  = tasksById.getValue(fork.taskId)
            val parent = tasksById[fork.parentTaskId]
            val from   = parent?.let { IdentityRules.display(it.identity) } ?: "removed"
            val group  = child.parentId?.let { tasksById[it]?.name } ?: "top level"
            PanelRow("${child.name}  ·  ${IdentityRules.display(child.identity)}", "forked from $from  ·  in $group")
        }

        private companion object { const val MAX_ROWS = 50 }
    }
}
