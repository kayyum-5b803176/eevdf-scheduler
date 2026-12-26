package com.eevdf.capabilities.tasklistscreen

import org.junit.Assert.assertEquals
import org.junit.Test

class RebuildOnceTest {

    private val queue = ArrayDeque<() -> Unit>()
    private val once = RebuildOnce { queue.addLast(it) }
    private val built = ArrayList<String>()
    private fun runMessages() { while (queue.isNotEmpty()) queue.removeFirst()() }

    // The real order in ListBuilderDelegate: a shown list comes after the list it is made from.
    private lateinit var queueShown: RebuildOnce.Item
    private lateinit var scheduleShown: RebuildOnce.Item
    private lateinit var counts: RebuildOnce.Item
    private val queueFlat = once.add { built += "queue"; queueShown.follow() }
    private val scheduleFlat = once.add { built += "schedule"; scheduleShown.follow(); counts.follow() }
    init {
        queueShown = once.add { built += "queue shown" }
        scheduleShown = once.add { built += "schedule shown" }
        counts = once.add { built += "counts" }
    }

    /** What one change of the tasks table reports: the raw tasks, then tasks, links and hardlinks. */
    private fun tasksChanged() {
        queueShown.data(); scheduleShown.data()
        repeat(3) { queueFlat.data(); scheduleFlat.data() }
        counts.data(); repeat(2) { scheduleShown.data() }
    }

    @Test fun `one change builds every list once, base lists first`() {
        tasksChanged()
        assertEquals(emptyList<String>(), built)
        runMessages()
        assertEquals(listOf("queue", "schedule", "queue shown", "schedule shown", "counts"), built)
    }

    @Test fun `changes that arrive together are one build, later ones build again`() {
        tasksChanged(); tasksChanged(); runMessages(); assertEquals(5, built.size)
        tasksChanged(); runMessages(); assertEquals(10, built.size)
    }

    @Test fun `a tap is built at once, with the list made from it`() {
        queueFlat.tap()
        assertEquals(listOf("queue", "queue shown"), built)
        runMessages()
        assertEquals(2, built.size)
    }

    @Test fun `a tap while data is waiting does not lose the data`() {
        queueFlat.data(); queueFlat.tap(); runMessages()
        assertEquals(listOf("queue", "queue shown", "queue", "queue shown"), built)
    }

    @Test fun `a list marked by a later one is not forgotten`() {
        lateinit var first: RebuildOnce.Item
        var again = true
        first = once.add { built += "first" }
        val last = once.add { built += "last"; if (again) { again = false; first.data() } }
        last.data(); runMessages()
        assertEquals(listOf("last", "first"), built)
    }
}
