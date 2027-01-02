package com.eevdf.capabilities.tasklistscreen

import com.eevdf.capabilities.tasklinks.Way
import com.eevdf.capabilities.taskstorage.MembershipAclRules

/**
 * Hardlink ACL × current selection.
 *
 * A [TaskInstanceRef] can name a door (hardlink placement) that the user later
 * hides the selected/running task through — from the ACL tab, or because a
 * saved selection is restored after the ACL changed. The task still exists and
 * still has its real placement (or, when its home group is hidden, another
 * hardlink), so the safe answer is to fall back to that placement instead of keeping a ref no on-screen row can match (which
 * made Next report "No other siblings" and silently credited a door the task
 * is no longer visible through).
 *
 * Extension functions rather than [TaskViewModel] members, so the ViewModel
 * does not grow.
 */

/** The rows that lead to a task where it is on screen now, itself first ([com.eevdf.capabilities.taskstorage.scheduling.ShownPlaces.way]). */
internal fun TaskViewModel.wayTo(taskId: String) =
    placed.shownPlaces(activeTasks.value.orEmpty(), activeTasksIncludingSleeping.value.orEmpty(), repository.links.value.orEmpty()).way(taskId)

/** [ref] itself when it is on screen, else a placement of the same task that is (7.98.22). Runs on every timer tick via [CurrentTaskOwner]. */
internal fun TaskViewModel.visibleRefOrReal(ref: TaskInstanceRef?): TaskInstanceRef? {
    val wanted = withoutHidingDoor(ref) ?: return null
    if (wanted.symlinkId != null) return wanted
    val places = placed.shownPlaces(activeTasks.value ?: return wanted, activeTasksIncludingSleeping.value.orEmpty(), repository.links.value ?: return wanted)
    return wanted.copy(membershipId = places.shownOr(wanted.place()).link)
}

/** [ref] itself when its door still shows the task (or it has no door, or it is a symlink ref); otherwise the task's REAL placement. */
private fun TaskViewModel.withoutHidingDoor(ref: TaskInstanceRef?): TaskInstanceRef? {
    if (ref == null || ref.symlinkId != null) return ref
    val doorId      = Way.nearest(ref.membershipId) ?: return ref
    val memberships = allTaskMemberships.value ?: return ref
    val acl         = allMembershipAcl.value ?: return ref
    if (acl.none { it.hidden } && memberships.none { it.newChildrenHidden }) return ref
    val door  = memberships.firstOrNull { it.id == doorId } ?: return ref
    val tasks = activeTasks.value ?: return ref
    val hidden = MembershipAclRules.isTaskHiddenThroughDoor(ref.taskId, door, acl) { id ->
        tasks.firstOrNull { it.id == id }?.parentId
    }
    return if (hidden) TaskInstanceRef.real(ref.taskId) else ref
}

/** Re-seats the current task on its real placement if its door now hides it. */
internal fun TaskViewModel.reseatIfDoorHidesCurrent() {
    val task = currentTask.value ?: return
    val ref  = currentInstanceRef.value ?: return
    val safe = visibleRefOrReal(ref) ?: return
    if (safe == ref) return
    // The next run goes to the groups of that placement.
    activeRunMembershipId = safe.membershipId
    currentTaskOwner.set(task, safe)
}
