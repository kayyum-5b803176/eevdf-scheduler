package com.eevdf.capabilities.taskstorage

/** The tasks for a box that was given them as rows it does not know. */
object TaskPlug {
    fun tasks(rows: List<Any>): List<Task> = rows.filterIsInstance<Task>()
}
