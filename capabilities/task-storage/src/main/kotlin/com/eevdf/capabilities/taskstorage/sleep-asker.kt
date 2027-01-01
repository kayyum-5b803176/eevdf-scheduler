package com.eevdf.capabilities.taskstorage

import com.eevdf.capabilities.logicgate.GateOutput
import com.eevdf.capabilities.logicgate.HiddenPlug
import com.eevdf.capabilities.logicgate.GateQuestion
import com.eevdf.capabilities.logicgate.Item
import com.eevdf.capabilities.taskscheduling.SleepPlug
import com.eevdf.capabilities.taskscheduling.WakeQuestion
import com.eevdf.capabilities.taskstorage.scheduling.PlacedTasks
import com.eevdf.kernel.network.Port

/** Asks who is hidden and who must wake. Why a task is hidden is not known here: every feature that hides tasks tells the gate (7.98.28). */
internal class SleepAsker(port: Port, private val now: () -> Long = System::currentTimeMillis) {
    private val gate = port.connect(HiddenPlug.READ)
    private val wake = port.connect(SleepPlug.WAKE)
    private val placed = PlacedTasks(port)

    /** The whole answer. Null: the box or the places did not answer, then every task is shown. */
    fun look(all: List<Task>, links: List<LinkRow>): GateOutput? {
        val items = placed.places(all, links)?.map { Item(it.task, it.group, it.link, it.holds) } ?: return null
        return gate.ask(GateQuestion(all.map { it.id }, items, all, now())).takeIf { it.known }
    }

    /** To show: [all] without the hidden ones. A feature that did not answer hides nothing. */
    fun shown(all: List<Task>, links: List<LinkRow>): List<Task> = look(all, links)?.let { seen -> all.filter { it.id !in seen.by } } ?: all

    /** To store something that follows from it: who is hidden, or null when one feature did not answer. Then nothing may be stored. */
    fun hidden(all: List<Task>, links: List<LinkRow>): Set<String>? = look(all, links)?.takeIf { it.missing.isEmpty() }?.by?.keys

    /** To store: [all] without the hidden ones, or null as in [hidden]. */
    fun awake(all: List<Task>, links: List<LinkRow>): List<Task>? = hidden(all, links)?.let { ids -> all.filter { it.id !in ids } }

    /** Who must wake now, groups first. */
    fun due(all: List<Task>, links: List<LinkRow>, nowMs: Long): List<Task>? {
        val held = placed.heldBySleep(all, links) ?: return null
        val due = wake.ask(WakeQuestion(all, held, nowMs)).takeIf { it.known }?.due ?: return null
        return if (due.isEmpty()) emptyList() else all.associateBy { it.id }.let { byId -> due.mapNotNull { byId[it] } }
    }
}
