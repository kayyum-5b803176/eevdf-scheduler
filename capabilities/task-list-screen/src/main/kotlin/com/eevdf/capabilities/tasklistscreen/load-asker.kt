package com.eevdf.capabilities.tasklistscreen

import com.eevdf.capabilities.taskscheduling.LoadAnswer
import com.eevdf.capabilities.taskscheduling.LoadPlug
import com.eevdf.capabilities.taskscheduling.LoadQuestion
import com.eevdf.kernel.network.CoreRouter
import com.eevdf.kernel.network.Node

/** Asks the load box (7.98.3). The one place of this screen that is connected to it. */
class LoadAsker(net: CoreRouter) {
    private val line = net.port(Node("task-list-screen", "load-asker.kt")).connect(LoadPlug.READ)

    fun of(question: LoadQuestion): LoadAnswer = line.ask(question)
}
