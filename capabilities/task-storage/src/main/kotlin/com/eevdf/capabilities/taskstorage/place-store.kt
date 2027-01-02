package com.eevdf.capabilities.taskstorage

import androidx.lifecycle.LiveData
import androidx.lifecycle.MediatorLiveData
import com.eevdf.capabilities.tasklinks.LinkType

/** One saved link of any type: [task] is shown in [group] too. [vruntime]: of that place, 0 when its type has none. */
class LinkRow(val type: LinkType, val id: String, val task: String, val group: String, val vruntime: Double, val createdAt: Long)

/**
 * Reads the links of every type, whatever table they are in (7.98.23). The only place that does, so who needs "all places" cannot forget a type.
 * A new type with a table of its own is added here.
 */
internal class PlaceStore(private val hardlinks: TaskMembershipDao, private val symlinks: TaskLinkDao) {

    suspend fun links(): List<LinkRow> = linkRows(hardlinks.getAllSync(), symlinks.getAllSync())

    /** The links that really put a task into a group, the oldest first and on every device in the same order. */
    suspend fun placements(): List<LinkRow> = linkRows(hardlinks.getAllSync(), emptyList()).sortedWith(compareBy({ it.createdAt }, { it.id }))

    /** Empty until both tables are read. */
    fun live(): LiveData<List<LinkRow>> = MediatorLiveData<List<LinkRow>>().apply {
        val hard = hardlinks.getAll()
        val sym = symlinks.getAll()
        fun rebuild() { value = linkRows(hard.value ?: return, sym.value ?: return) }
        addSource(hard) { rebuild() }
        addSource(sym) { rebuild() }
    }
}

internal fun linkRows(hardlinks: List<TaskMembership>, symlinks: List<TaskLink>): List<LinkRow> =
    hardlinks.map { LinkRow(LinkType.HARDLINK, it.id, it.taskId, it.groupId, it.vruntime, it.createdAt) } +
        symlinks.map { LinkRow(LinkType.SYMLINK, it.id, it.targetTaskId, it.hostGroupId, 0.0, it.createdAt) }
