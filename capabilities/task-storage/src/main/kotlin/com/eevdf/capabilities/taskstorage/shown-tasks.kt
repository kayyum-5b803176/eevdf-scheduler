package com.eevdf.capabilities.taskstorage

import androidx.lifecycle.LiveData
import androidx.lifecycle.MediatorLiveData
import androidx.lifecycle.MutableLiveData
import com.eevdf.kernel.network.CoreRouter

/** The tasks that are shown, always up to date: after a change in the table, when the clock changes who is hidden, when a feature says so. */
internal class ShownTasks(private val all: LiveData<List<Task>>, private val links: LiveData<List<LinkRow>>, private val sleep: SleepAsker, net: CoreRouter, now: () -> Long) {
    /** Who is hidden only on one tab. */
    val hiddenOn = MutableLiveData<Map<String, Set<String>>>(emptyMap())
    val list = MediatorLiveData<List<Task>>()
    private val again = LookAgain(net, now, ::look)

    init {
        list.addSource(all) { look() }
        list.addSource(links) { look() }
    }

    private fun look() {
        val tasks = all.value ?: return
        val seen = sleep.look(tasks, links.value ?: return)
        hiddenOn.value = seen?.on.orEmpty()
        again.at(seen?.until ?: Long.MAX_VALUE)
        list.value = if (seen == null) tasks else tasks.filter { it.id !in seen.by }
    }
}
