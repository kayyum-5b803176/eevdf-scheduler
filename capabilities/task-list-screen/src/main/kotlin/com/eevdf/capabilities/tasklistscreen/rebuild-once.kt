package com.eevdf.capabilities.tasklistscreen

/**
 * Builds a list once per change, however many of its sources report that change (7.78.3). Main thread only.
 *
 * One change of the tasks table is reported by the tasks, the links, the hardlinks and every list made from them. Each report used to
 * build the whole list again: 21 builds where 6 are needed. Now a report only marks the list, and the marked ones are built together in
 * the next main thread message, in the order they were [add]ed: a list made from another one must be added after it.
 *
 * [post] runs a block in the next main thread message.
 */
internal class RebuildOnce(private val post: (() -> Unit) -> Unit) {

    private val lists = ArrayList<Item>()
    private var posted = false
    private var building = false

    fun add(build: () -> Unit): Item = Item(build).also { lists += it }

    inner class Item(private val build: () -> Unit) {
        private var marked = false

        /** Data changed: build with everything else that this change touches. */
        fun data() {
            marked = true
            if (!posted && !building) { posted = true; post(::buildMarked) }
        }

        /** The person tapped something, or chose another view: build at once. */
        fun tap() = build()

        /** The list this one is made from was built: go with it, whether that was for [data] or a [tap]. */
        fun follow() { if (building) marked = true else build() }

        internal fun buildIfMarked() { if (marked) { marked = false; build() } }
        internal val waits get() = marked
    }

    private fun buildMarked() {
        posted = false
        building = true
        try { lists.forEach { it.buildIfMarked() } } finally { building = false }
        // Marked by a list that comes after it: the next message builds it.
        if (lists.any { it.waits } && !posted) { posted = true; post(::buildMarked) }
    }
}
