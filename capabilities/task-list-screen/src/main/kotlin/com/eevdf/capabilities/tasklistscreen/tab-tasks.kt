package com.eevdf.capabilities.tasklistscreen

import androidx.lifecycle.LiveData

/** The rows of one tab: all that are shown, without those of a task that a feature hides only there. */
internal class TabRows<R>(private val tab: String, private val rows: LiveData<List<R>>, private val hiddenOn: LiveData<Map<String, Set<String>>>, private val task: (R) -> String) {
    fun now(): List<R> = hiddenOn.value?.get(tab).orEmpty().let { off -> rows.value.orEmpty().filter { task(it) !in off } }
}
