package com.eevdf.capabilities.buslog

import com.eevdf.kernel.eventbus.BusRecord

/**
 * The order of the Traffic rows (7.77.3), chosen with the toolbar's sort button. Pure.
 *
 * A row without the value (a v1 event has no size and no time taken; a typed packet has no size) comes after all the others in both
 * directions, so it never hides the ones being compared. Equal rows stay newest first.
 */
object TrafficSort {

    enum class By(val option: String) { TIME("Time"), SIZE("Size"), PROCESS("Process") }
    enum class Order(val option: String) { ASCENDING("Ascending"), DESCENDING("Descending") }

    /** What the sheet has chosen; the default is the log as it always was, newest first. */
    data class Choice(val by: By = By.TIME, val order: Order = Order.DESCENDING)

    val byOptions: List<String> = By.values().map { it.option }
    val orderOptions: List<String> = Order.values().map { it.option }
    fun choiceOf(by: String, order: String): Choice = Choice(By.values().first { it.option == by }, Order.values().first { it.option == order })

    /** [records] as the log gives them: newest first. */
    fun sorted(records: List<BusRecord>, choice: Choice): List<BusRecord> {
        val value: (BusRecord) -> Long? = when (choice.by) {
            By.TIME -> return if (choice.order == Order.DESCENDING) records else records.asReversed()
            By.SIZE -> ::bytesOf
            By.PROCESS -> { r -> r.packet?.elapsedMillis ?: r.multicast?.elapsedMillis }
        }
        val (with, without) = records.partition { value(it) != null }
        return (if (choice.order == Order.DESCENDING) with.sortedByDescending(value) else with.sortedBy(value)) + without
    }

    /** The bytes a packet weighs, the same number as its sheet shows; 0 for a request that carries nothing, null when it has no size. */
    fun bytesOf(record: BusRecord): Long? {
        val (bytes, request) = record.packet?.let { it.encodedBytes to it.request } ?: record.multicast?.let { it.encodedBytes to it.request } ?: return null
        return if (bytes > 0) bytes.toLong() else if (PacketSheet.isEmpty(request)) 0L else null
    }

    /** The row's metric line; while sorting by size it starts with the size, which the row does not show otherwise. */
    fun metric(record: BusRecord, choice: Choice, metric: String): String =
        if (choice.by == By.SIZE) (bytesOf(record)?.let { "$it bytes" } ?: "no size") + " · $metric" else metric
}
