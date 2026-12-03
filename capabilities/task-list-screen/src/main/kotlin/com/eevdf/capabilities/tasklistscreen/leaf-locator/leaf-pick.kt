package com.eevdf.capabilities.tasklistscreen.leaflocator

/**
 * One row of a tab's outline, reduced to what finding a leaf needs. [canSelect] is the screen's own rule for a
 * row that can be landed on: not completed, not the interrupt task, not a row shown only as filter context.
 */
internal data class OutlineRow(
    val taskId: String,
    val depth: Int,
    val isGroup: Boolean,
    val canSelect: Boolean,
    /** A symlink / hardlink placement rather than the task's own place. */
    val isLinkRow: Boolean = false,
)

/**
 * The pure part of the leaf locator: which row is "the first leaf of a group" and which groups must be open for
 * that group to be on screen at all. No Android, no state — so what it promises can be tested without a phone.
 *
 * The rows themselves are NEVER worked out here: they are the list builder's own outline of the tab, so the leaf
 * found is the leaf the screen shows, and nothing here can drift from how the list is ordered.
 */
internal object LeafPick {

    /**
     * The index of the first selectable leaf under the row of [groupId] in [rows] (top to bottom, as the tab
     * shows them), or null when the group has no row (it is not on screen) or nothing under it can be selected.
     * A row of the group's own place is preferred over a link to it.
     */
    fun firstLeafIndexUnder(rows: List<OutlineRow>, groupId: String): Int? {
        val groupIdx = rows.indexOfFirst { it.taskId == groupId && it.isGroup && !it.isLinkRow }.takeIf { it >= 0 }
            ?: rows.indexOfFirst { it.taskId == groupId && it.isGroup }.takeIf { it >= 0 }
            ?: return null
        val groupDepth = rows[groupIdx].depth
        var i = groupIdx + 1
        while (i < rows.size && rows[i].depth > groupDepth) {      // everything below the group, until a row that is not under it
            if (!rows[i].isGroup && rows[i].canSelect) return i
            i++
        }
        return null
    }

    /**
     * The index of the row of the leaf [leafId] itself in [rows], or null when it has no row (it is not on
     * screen). A row of the leaf's own place is preferred over a link to it.
     */
    fun rowIndexOfLeaf(rows: List<OutlineRow>, leafId: String): Int? =
        rows.indexOfFirst { it.taskId == leafId && !it.isGroup && !it.isLinkRow }.takeIf { it >= 0 }
            ?: rows.indexOfFirst { it.taskId == leafId && !it.isGroup }.takeIf { it >= 0 }

    /**
     * The groups that must be open for [targetId] to be on screen, and nothing more:
     *   • a LEAF — every group above it;
     *   • a GROUP — every group above it, the group itself, and every group below it ([groupsBelow]).
     * Groups elsewhere are never listed. [parentOf] answers a task's parent id (null at the top).
     */
    fun groupsToOpen(targetId: String, targetIsGroup: Boolean, parentOf: (String) -> String?, groupsBelow: List<String>): List<String> {
        val above = ancestorsOf(targetId, parentOf)
        return if (targetIsGroup) above + targetId + groupsBelow else above
    }

    /**
     * Is [taskId] the task [rootId] itself or anything below it? A woken group stands for everything inside it. A
     * null [taskId] (nothing is current) is inside nothing. [parentOf] answers a task's parent id (null at the top); a
     * parent loop in the data ends the walk.
     */
    fun isWithin(taskId: String?, rootId: String, parentOf: (String) -> String?): Boolean {
        var id = taskId
        val seen = HashSet<String>()
        while (id != null && seen.add(id)) {
            if (id == rootId) return true
            id = parentOf(id)
        }
        return false
    }

    /**
     * The ids of [groupId]'s ancestors, nearest first. A group inside a closed group is not on screen, so its
     * ancestors have to be open too. [parentOf] answers a task's parent id (null at the top). A parent loop in the
     * data ends the walk instead of repeating forever.
     */
    fun ancestorsOf(groupId: String, parentOf: (String) -> String?): List<String> {
        val out = ArrayList<String>()
        val seen = HashSet<String>().apply { add(groupId) }
        var p = parentOf(groupId)
        while (p != null && seen.add(p)) {
            out += p
            p = parentOf(p)
        }
        return out
    }
}
