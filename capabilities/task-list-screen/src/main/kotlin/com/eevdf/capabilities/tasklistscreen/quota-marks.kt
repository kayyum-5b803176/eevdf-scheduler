package com.eevdf.capabilities.tasklistscreen

import com.eevdf.capabilities.taskscheduling.QuotaState
import com.eevdf.capabilities.tasklinks.PathStart
import com.eevdf.capabilities.taskstorage.TaskDisplayItem

/** What a card shows about quota; the later one is stronger. */
internal enum class QuotaMark { NONE, NEARLY, OVER }

/**
 * Marks every row that is over its quota or nearly, itself or because of a group above it (7.98.26). The one place for every list: the builders
 * make rows and know nothing about quota, and each list goes through here last. So a new list, tab or type of link has it without doing anything.
 *
 * A row under another one takes over what that one has. For a row at the top of the list the groups above it are not on screen (drill-down, the
 * Sleep, Wait and Wake tabs), so the place box says which they are.
 */
internal fun TaskViewModel.withQuota(items: List<TaskDisplayItem>): List<TaskDisplayItem> {
    val all = activeTasksIncludingSleeping.value ?: return items
    val now = clock.nowEpochMillis()
    val known = HashMap<String, QuotaMark>()
    val byId = all.associateBy { it.id }
    fun of(taskId: String): QuotaMark = known.getOrPut(taskId) {
        when (byId[taskId]?.let { quota.of(it, now).state }) { QuotaState.OVER -> QuotaMark.OVER; QuotaState.NEARLY -> QuotaMark.NEARLY; else -> QuotaMark.NONE }
    }
    return marked(items, own = ::of) { top ->
        // With groups switched off they have no say.
        val paths = if (settings.groupsEnabled.value == true) placed.above(all, repository.links.value.orEmpty(), top) else null
        top.indices.map { at -> paths?.get(at)?.groups.orEmpty().maxOfOrNull(::of) ?: QuotaMark.NONE }
    }
}

/** [own]: the mark of a task itself. [above]: for the rows at the top, the strongest mark of the groups above each. Arrows and finished tasks are left as they are. */
internal fun marked(items: List<TaskDisplayItem>, own: (String) -> QuotaMark, above: (List<PathStart>) -> List<QuotaMark>): List<TaskDisplayItem> {
    fun TaskDisplayItem.isMarked() = symlinkId == null && !task.isCompleted
    val top = items.filter { it.depth == 0 && it.isMarked() }
    if (items.isEmpty()) return items
    val ofTop = above(top.map { TaskInstanceRef.of(it).place() }).iterator()
    val line = ArrayList<QuotaMark>()          // the row above, at each depth
    return items.map { item ->
        if (!item.isMarked()) return@map item
        val from = if (item.depth == 0) ofTop.next() else line.getOrElse(item.depth - 1) { QuotaMark.NONE }
        val mark = maxOf(from, own(item.task.id))
        while (line.size > item.depth) line.removeAt(line.lastIndex)
        while (line.size < item.depth) line.add(from)
        line.add(mark)
        if (mark == QuotaMark.NONE) item else item.copy(effectiveQuotaExceeded = mark == QuotaMark.OVER, effectiveQuotaWarning = mark == QuotaMark.NEARLY)
    }
}
