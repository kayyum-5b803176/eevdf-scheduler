package com.eevdf.capabilities.taskstorage

import com.eevdf.capabilities.taskscheduling.SleepPlug
import com.eevdf.capabilities.taskscheduling.SleepQuestion
import com.eevdf.capabilities.taskscheduling.WakeQuestion
import com.eevdf.capabilities.taskstorage.scheduling.PlacedTasks
import com.eevdf.kernel.network.Port

/**
 * Who is hidden: the sleep box says who is away itself, the place box who is hidden with its groups (7.98.22). Null: one of them did not
 * answer. Then the lists show every task, and nothing that follows from it is stored.
 */
internal class SleepAsker(port: Port) {
    private val sleep = port.connect(SleepPlug.SLEEP)
    private val wake = port.connect(SleepPlug.WAKE)
    private val placed = PlacedTasks(port)

    /** Who has no place that is shown: asleep, waiting for a slot, or only in groups that are hidden. */
    fun hidden(all: List<Task>, links: List<LinkRow>): Set<String>? {
        val away = sleep.ask(SleepQuestion(all)).takeIf { it.known }?.away ?: return null
        return placed.held(all, links, away)?.let { away + it }
    }

    /** [all] without the hidden ones: what every list and every average sees. */
    fun awake(all: List<Task>, links: List<LinkRow>): List<Task>? =
        hidden(all, links)?.let { ids -> if (ids.isEmpty()) all else all.filter { it.id !in ids } }

    /** Who must wake now, groups first. */
    fun due(all: List<Task>, links: List<LinkRow>, nowMs: Long): List<Task>? {
        val held = placed.heldBySleep(all, links) ?: return null
        val due = wake.ask(WakeQuestion(all, held, nowMs)).takeIf { it.known }?.due ?: return null
        return if (due.isEmpty()) emptyList() else all.associateBy { it.id }.let { byId -> due.mapNotNull { byId[it] } }
    }
}
