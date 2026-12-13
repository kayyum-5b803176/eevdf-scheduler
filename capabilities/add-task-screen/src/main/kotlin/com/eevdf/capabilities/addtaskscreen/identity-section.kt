package com.eevdf.capabilities.addtaskscreen

import androidx.lifecycle.lifecycleScope
import com.eevdf.capabilities.taskstorage.IdentityKind
import com.eevdf.capabilities.taskstorage.IdentityRules
import com.eevdf.capabilities.taskstorage.Task
import kotlinx.coroutines.launch

/**
 * Identity of [AddTaskActivity] — replaces the old free-text Category field.
 *
 * A task's identity is a KIND the person picks and an ID the system generates, shown as `kind:id` everywhere else
 * (`process:101`). The person never types the ID, the way a PID is never typed: it is the smallest free number >= 101 in
 * that kind's own pool (1-100 are reserved for the system — see IdentityRules in task-storage).
 *
 * What is shown is a PREVIEW. Nothing is reserved until Save: the repository picks the final number under a lock, so two
 * saves at the same moment can never take the same one.
 *
 * Edit rules:
 *   • Kind left alone  → the task keeps the number it has.
 *   • Kind changed     → the number shown is the smallest free one in the NEW kind's pool.
 *   • Kind put back    → the original number is shown again.
 * The actual move to the new pool happens on Save (TaskRepository.changeIdentityKind).
 */

internal val identityKinds: List<IdentityKind> = IdentityKind.values().toList()
internal val identityKindLabels: List<String> = identityKinds.map { it.label }

internal fun AddTaskActivity.openIdentitySheet() = sheet {
    title("Identity")
    note("The kind of task. The number is made for you and is only reserved when you save.")
    radios(identityKindLabels, draft.kind.label) { picked ->
        draft.kind = identityKinds.firstOrNull { it.label == picked } ?: IdentityKind.DEFAULT
        revalidateParentForKind()          // the parent picker follows the kind; a parent it no longer allows is cleared
        refreshIdentityId()
    }
    hairline()
    line(draft.kind.idLabel, if (identityPoolFull) "none free" else identityPreviewId?.toString() ?: "…")
}

/** Looks up the number for [TaskDraft.kind] and shows it (the card line and an open sheet). */
internal fun AddTaskActivity.refreshIdentityId() {
    val kind = draft.kind

    // Editing and the kind is the one the task already has (never touched, or put back): it keeps its own number.
    val owned = existingTask?.let { IdentityRules.parse(it.identity) }
    if (owned != null && owned.kind == kind) { showIdentityId(owned.id); return }

    lifecycleScope.launch {
        val next = viewModel.nextIdentityId(kind, existingTaskId)
        // Another kind may have been picked while this was running — only the latest pick counts.
        if (kind != draft.kind) return@launch
        // In edit mode this lookup can start before the task has loaded. If it arrived meanwhile and already owns a
        // number in this kind, that number wins over the one just looked up.
        val ownedNow = existingTask?.let { IdentityRules.parse(it.identity) }
        if (ownedNow != null && ownedNow.kind == kind) { showIdentityId(ownedNow.id); return@launch }
        if (next == null) {
            identityPoolFull = true
            identityPreviewId = null
            redrawAfterIdentity()
        } else {
            showIdentityId(next)
        }
    }
}

private fun AddTaskActivity.showIdentityId(id: Int) {
    identityPoolFull = false
    identityPreviewId = id
    redrawAfterIdentity()
}

private fun AddTaskActivity.redrawAfterIdentity() {
    showTaskLine()
    form?.sync?.invoke()
    openSheet?.refresh()
}

/** Restores the kind (and its number) from [task]. */
internal fun AddTaskActivity.populateIdentitySection(task: Task) {
    draft.kind = IdentityRules.parseKind(task.identity) ?: IdentityKind.DEFAULT
    refreshIdentityId()
}

/**
 * The identity string to hand to the repository: `kind:id` using the number on screen, or just `kind:` while it is still
 * being looked up (the repository then picks the number itself). The repository keeps the number only if it is still free.
 */
internal fun AddTaskActivity.identityForSave(): String {
    val id = identityPreviewId
    return if (id != null) IdentityRules.format(draft.kind, id) else "${draft.kind.key}:"
}
