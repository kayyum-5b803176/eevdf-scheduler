package com.eevdf.capabilities.addtaskscreen

import androidx.lifecycle.lifecycleScope
import com.eevdf.capabilities.designsystem.entities.SkeletonIcon
import com.eevdf.capabilities.taskstorage.Task
import com.eevdf.capabilities.taskstorage.TaskLoadFactor
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Load Factor card — a 3-scale human effort model (cognitive, physical, emotional; 1–7 each) that becomes one number 0–100.
 *
 * Auto (the default) means the load is inherited: the task takes its parent group's load (or the default when it has no
 * parent), and the three scales show those inherited values. Switching Auto off lets the person set the scales.
 * A [TaskLoadFactor] side-table entry is written on Save either way (see save-handler.kt).
 */

internal fun AddTaskActivity.bindLoadCard() {
    loadCard = screen.menu("load")
    loadCard.icon(SkeletonIcon.TUNE) { openLoadSheet() }
}

internal fun AddTaskActivity.showLoadLine() {
    val combined = TaskLoadFactor.compute(draft.cognitive, draft.physical, draft.emotional).toInt()
    loadCard.metric = "combined $combined / 100" + if (draft.loadManual) "" else " · auto"
}

internal fun AddTaskActivity.openLoadSheet() = sheet {
    title("Load factor")
    note("How demanding the task is for you. Auto takes the load of the parent group.")
    switch("Auto (inherit from parent)", !draft.loadManual) { auto -> draft.loadManual = !auto }
    slider("Cognitive", 1, 7, draft.cognitive, enabled = draft.loadManual) { draft.cognitive = it }
    slider("Physical", 1, 7, draft.physical, enabled = draft.loadManual) { draft.physical = it }
    slider("Emotional", 1, 7, draft.emotional, enabled = draft.loadManual) { draft.emotional = it }
}

private fun AddTaskActivity.setScales(cognitive: Int, physical: Int, emotional: Int) {
    draft.cognitive = cognitive
    draft.physical = physical
    draft.emotional = emotional
    refreshCards()          // the merged card's line, or the isolated page's scales
    openSheet?.refresh()
}

/** Old tasks that have only a stored number: a rough slider position for it. */
private fun approximateSlider(loadFactor: Double): Int =
    ((loadFactor / 100.0) * 6.0 + 1.0).roundToInt().coerceIn(1, 7)

/**
 * The sliders [startTask] effectively uses: its own if it has manual ones, otherwise its parent's, and so on up; the
 * defaults when nothing on the way up is manual.
 */
private suspend fun AddTaskActivity.resolveEffectiveSliders(startTask: Task): Triple<Int, Int, Int> {
    var current: Task? = startTask
    while (current != null) {
        val entry = viewModel.getLoadFactor(current.id)
        if (entry != null && entry.enabled) return Triple(entry.cognitive, entry.physical, entry.emotional)
        val parentId = current.parentId ?: break
        current = viewModel.getTaskById(parentId)
    }
    return Triple(TaskLoadFactor.DEFAULT_COGNITIVE, TaskLoadFactor.DEFAULT_PHYSICAL, TaskLoadFactor.DEFAULT_EMOTIONAL)
}

/** A parent was chosen while the load is on Auto: show what it effectively uses. */
internal fun AddTaskActivity.applyParentLoadFactor(parentTask: Task) {
    draft.loadManual = false
    lifecycleScope.launch {
        val (c, p, e) = resolveEffectiveSliders(parentTask)
        setScales(c, p, e)
    }
}

/** The parent was removed while the load is on Auto: back to the defaults. */
internal fun AddTaskActivity.resetLoadFactorToDefault() {
    draft.loadManual = false
    setScales(TaskLoadFactor.DEFAULT_COGNITIVE, TaskLoadFactor.DEFAULT_PHYSICAL, TaskLoadFactor.DEFAULT_EMOTIONAL)
}

/** Restores the scales from the side table (or the parent chain, or the stored number). */
internal fun AddTaskActivity.populateLoadFactorSection(task: Task) {
    lifecycleScope.launch {
        val entry   = task.id.takeIf { it.isNotEmpty() }?.let { viewModel.getLoadFactor(it) }
        val enabled = entry?.enabled ?: false

        val (c, p, e) = if (enabled) {
            Triple(entry!!.cognitive, entry.physical, entry.emotional)
        } else {
            val defaults = Triple(TaskLoadFactor.DEFAULT_COGNITIVE, TaskLoadFactor.DEFAULT_PHYSICAL, TaskLoadFactor.DEFAULT_EMOTIONAL)
            val parentId = task.parentId
            if (parentId == null) {
                defaults
            } else {
                val parentTask = viewModel.getTaskById(parentId)
                when {
                    parentTask != null    -> resolveEffectiveSliders(parentTask)
                    entry != null         -> Triple(entry.cognitive, entry.physical, entry.emotional)
                    task.loadFactor > 0.0 -> approximateSlider(task.loadFactor).let { Triple(it, it, it) }
                    else                  -> defaults
                }
            }
        }
        draft.loadManual = enabled
        setScales(c, p, e)
    }
}
