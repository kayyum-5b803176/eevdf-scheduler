package com.eevdf.capabilities.statsscreens

import com.eevdf.capabilities.runhistory.RunDailySummary
import com.eevdf.capabilities.runhistory.RunLogEntry

/** A task or a group, as far as its place in the tree matters. */
internal data class StatsNode(val id: String, val parentId: String?, val isGroup: Boolean)

/**
 * Which row of a statistics card a task belongs to (7.79.0). A card shows one level: the top (null) or the inside of one group. A task
 * deeper down counts for the group at that level that holds it. With [grouped] off every task is its own row, as before 7.79.0.
 *
 * The numbers are not calculated here: runs and days are handed on with the row's id in place of the task's ([runs], [days]), and the
 * card counts them exactly as it counts tasks.
 */
internal class StatsTree(nodes: List<StatsNode>, val grouped: Boolean) {
    private val byId = nodes.associateBy { it.id }
    private val levels = HashMap<String?, HashMap<String, String?>>()

    /** True when a tap on [id] opens a level. */
    fun opens(id: String): Boolean = grouped && byId[id]?.isGroup == true

    /** The row at [level] that [id] counts for: itself, or the group that holds it. Null when it is not inside [level]. */
    fun rowOf(id: String, level: String?): String? {
        if (!grouped) return id
        val known = levels.getOrPut(level) { HashMap() }
        if (id in known) return known[id]
        return find(id, level).also { known[id] = it }
    }

    private fun find(id: String, level: String?): String? {
        var row = id
        val seen = HashSet<String>()
        while (seen.add(row)) {
            // A parent that is gone or is not a group cannot be opened: what is in it stands at the top.
            val parent = byId[row]?.parentId?.takeIf { byId[it]?.isGroup == true }
            if (parent == level) return row
            row = parent ?: return null
        }
        return if (level == null) id else null   // groups inside each other in a ring: damaged data, still shown
    }

    /** The runs inside [level], each under its row. A switch from outside [level] has no row to come from. */
    fun runs(entries: List<RunLogEntry>, level: String?): List<RunLogEntry> =
        if (!grouped) entries
        else entries.mapNotNull { e -> rowOf(e.taskId, level)?.let { row -> e.copy(taskId = row, prevTaskId = e.prevTaskId?.let { rowOf(it, level) }) } }

    /** The days inside [level], one for each row and day. */
    fun days(daily: List<RunDailySummary>, level: String?): List<RunDailySummary> =
        if (!grouped) daily
        else daily.mapNotNull { d -> rowOf(d.taskId, level)?.let { d.copy(taskId = it) } }
            .groupBy { it.taskId to it.dayEpoch }
            .map { (_, same) ->
                same.first().copy(
                    totalSecs = same.sumOf { it.totalSecs },
                    runCount = same.sumOf { it.runCount },
                    switchInCount = same.sumOf { it.switchInCount },
                )
            }
}

/** Where one card is, and the way back and forward, like a browser: opening something new forgets the way forward. */
internal class StatsSteps {
    private val before = ArrayList<String?>()
    private val after = ArrayList<String?>()

    /** The open group; null at the top. */
    var level: String? = null
        private set

    val canBack: Boolean get() = before.isNotEmpty()
    val canForward: Boolean get() = after.isNotEmpty()

    fun open(group: String) { before += level; level = group; after.clear() }
    fun back() { if (canBack) { after += level; level = before.removeAt(before.lastIndex) } }
    fun forward() { if (canForward) { before += level; level = after.removeAt(after.lastIndex) } }
    fun reset() { before.clear(); after.clear(); level = null }
}
