package com.eevdf.capabilities.addtaskscreen

import androidx.lifecycle.lifecycleScope
import com.eevdf.capabilities.taskstorage.Task
import com.eevdf.kernel.eventbus.Topics
import kotlinx.coroutines.launch

/**
 * Wake profile card: what a leaf task does when it wakes from sleep (the same four profiles as the task profile).
 * Groups have none: the card's options are greyed for a group. The profile lives in task-wake; this screen asks for it and
 * sets it over the kernel bus (never by calling task-wake), and publishes only when the person changed it.
 */

internal const val WAKE_PROFILE_DEFAULT = "ALARM"

internal fun AddTaskActivity.bindWake() {
    wakeCard = screen.choice("wake")
    wakeCard.bind({ taskTypeLabel(draft.wake) }, { draft.wake = taskTypeValue(it) })
    wakeCard.disabled = { if (draft.isGroup) taskTypeLabels.associateWith { "not for groups" } else emptyMap() }
}

internal fun AddTaskActivity.showWake() {
    wakeCard.selected = taskTypeLabel(draft.wake)
}

internal fun AddTaskActivity.populateWakeSection(task: Task) {
    lifecycleScope.launch {
        val profile = bus.request(Topics.WAKE_PROFILE_QUERY, task.id, "add-task-screen") ?: WAKE_PROFILE_DEFAULT
        loadedWakeProfile = profile
        draft.wake = profile
        showWake()
    }
}
