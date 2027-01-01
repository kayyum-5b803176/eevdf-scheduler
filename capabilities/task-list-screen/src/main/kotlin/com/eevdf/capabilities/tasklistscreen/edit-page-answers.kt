package com.eevdf.capabilities.tasklistscreen

import com.eevdf.capabilities.taskscheduling.WeightAnswer

/** What the edit page asks the boxes through this screen's model (7.98.7), until each box brings its own part of that page. */

/** Would a task have to wait for a slot when it is saved into [parentId]? [taskId]: null for a new one. */
fun TaskViewModel.wouldWait(taskId: String?, parentId: String): Boolean =
    slots.wouldWait(taskId.orEmpty(), parentId, activeTasksIncludingSleeping.value.orEmpty(), clock.nowEpochMillis())

/** What pinning [percent] of the list [parentId] would mean for [taskId] (null: a new task). */
fun TaskViewModel.pinning(percent: Double, parentId: String?, taskId: String?, fallback: Double): WeightAnswer =
    shares.pinning(percent, parentId, taskId, activeTasks.value.orEmpty(), fallback)
