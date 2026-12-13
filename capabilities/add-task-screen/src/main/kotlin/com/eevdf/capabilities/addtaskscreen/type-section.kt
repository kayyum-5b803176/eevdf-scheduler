package com.eevdf.capabilities.addtaskscreen

import com.eevdf.capabilities.designsystem.output.FormSheet

/**
 * The Type icon of the Task card: the Group switch (only while groups are enabled) and the interrupt task rows.
 * Also the shared names of the task profiles (Default, Notice, Alert, Custom) used by the run cycle sheet and the wake card.
 */

internal val taskTypeLabels = listOf("Default", "Notice", "Alert", "Custom")
internal val taskTypeValues = listOf("DEFAULT", "NOTIFICATION", "ALARM", "CUSTOM")

internal val resumeTypeLabels = listOf("Middle", "Initial")
internal val resumeTypeValues  = listOf("MIDDLE", "INITIAL")

internal fun taskTypeLabel(value: String): String = taskTypeLabels[taskTypeValues.indexOf(value).coerceAtLeast(0)]
internal fun taskTypeValue(label: String): String = taskTypeValues.getOrElse(taskTypeLabels.indexOf(label)) { "DEFAULT" }

internal fun AddTaskActivity.openTypeSheet() = sheet {
    title("Type")
    if (groupsEnabled) {
        switch("Group", draft.isGroup) { draft.isGroup = it }
        note("A group holds other tasks. A group has no wake profile.")
        hairline()
    }
    interruptRows(this@openTypeSheet)
}
