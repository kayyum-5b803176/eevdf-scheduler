package com.eevdf.capabilities.taskstorage

import com.eevdf.capabilities.taskscheduling.SleepPlug
import com.eevdf.capabilities.taskscheduling.SleepQuestion
import com.eevdf.capabilities.taskscheduling.WakeQuestion
import com.eevdf.kernel.network.Port

/** Asks the sleep box (7.98.4). Null: it did not answer. Then the lists show every task, and nothing that follows from it is stored. */
internal class SleepAsker(port: Port) {
    private val sleep = port.connect(SleepPlug.SLEEP)
    private val wake = port.connect(SleepPlug.WAKE)

    /** Who is hidden: asleep, or waiting for a slot. */
    fun hidden(all: List<Task>): Set<String>? = sleep.ask(SleepQuestion(all)).takeIf { it.known }?.hidden

    /** [all] without the hidden ones: what every list and every average sees. */
    fun awake(all: List<Task>): List<Task>? = hidden(all)?.let { ids -> if (ids.isEmpty()) all else all.filter { it.id !in ids } }

    /** Who must wake now, groups first. */
    fun due(all: List<Task>, nowMs: Long): List<Task>? = wake.ask(WakeQuestion(all, nowMs)).takeIf { it.known }?.let { answer ->
        if (answer.due.isEmpty()) emptyList() else all.associateBy { it.id }.let { byId -> answer.due.mapNotNull { byId[it] } }
    }
}
