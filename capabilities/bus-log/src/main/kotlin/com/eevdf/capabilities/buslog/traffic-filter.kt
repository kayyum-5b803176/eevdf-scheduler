package com.eevdf.capabilities.buslog

import com.eevdf.kernel.eventbus.BusRecord
import com.eevdf.kernel.eventbus.PacketResult

/**
 * Which Traffic rows show, and the one-line summary above them (7.48.0). Pure: records in, records or numbers out.
 *
 * A packet that went through and stayed inside one capability is the routine of a working app (the alarm's own steps, each a local
 * packet), so it is hidden unless [SHOW_INSIDE] is chosen; one that did not go through always shows. [PROBLEMS_ONLY] keeps only what
 * did not go through (and a group send with a lost or failed member), and drops bus events and good packets.
 */
object TrafficFilter {

    /** The two choices offered above the topics in the filter sheet. */
    const val PROBLEMS_ONLY = "Only problems"
    const val SHOW_INSIDE = "Show packets inside one capability"

    /** The two buses, told apart in the log (7.56.0): v1 is the events (published facts), v2 is the packets (a request with a reply). */
    enum class Version(val tag: String, val option: String) {
        V1("v1", "v1 · Events"),
        V2("v2", "v2 · Packets"),
    }

    /** Which bus a row belongs to: a row with a packet is v2, any other is a v1 event. */
    fun versionOf(record: BusRecord): Version = if (record.packet != null || record.multicast != null) Version.V2 else Version.V1

    /** What the filter sheet has chosen: [topics] empty means every topic; [versions] empty means both buses. */
    class Choice(
        val topics: Set<String> = emptySet(), val problemsOnly: Boolean = false, val showInside: Boolean = false,
        val versions: Set<Version> = emptySet(),
    )

    /** The packet counts of a time window: all packets, those that did not go through, and routine local ones left out of the list. */
    class Summary(val packets: Int, val problems: Int, val hiddenInside: Int)

    private const val WINDOW_MILLIS = 5 * 60 * 1000L

    /** Did this row not go through? A packet by its result; any other row by the lost/stopped/failed hop its text records. */
    fun isProblem(record: BusRecord): Boolean =
        record.multicast?.let { it.refused != null || it.members.any { m -> m.result != PacketResult.OK } }
            ?: record.packet?.let { it.result != PacketResult.OK } ?: TrafficNote.of(record.payload).isNotEmpty()

    private fun isRoutineInside(record: BusRecord): Boolean =
        record.packet?.let { it.local && it.result == PacketResult.OK } ?: false

    fun visible(records: List<BusRecord>, choice: Choice): List<BusRecord> = records.filter { record ->
        (choice.versions.isEmpty() || versionOf(record) in choice.versions) &&
            (choice.topics.isEmpty() || record.topicName in choice.topics) &&
            (!choice.problemsOnly || isProblem(record)) &&
            (choice.showInside || !isRoutineInside(record))
    }

    /** The counts for the last five minutes up to [nowMs]. */
    fun summary(records: List<BusRecord>, nowMs: Long): Summary {
        val packets = records.filter { (it.packet != null || it.multicast != null) && it.timestampMs >= nowMs - WINDOW_MILLIS }
        return Summary(packets.size, packets.count { isProblem(it) }, packets.count { isRoutineInside(it) })
    }

    /** The summary row's second line, or empty when no packet was sent in the window. */
    fun summaryText(summary: Summary, showInside: Boolean): String {
        if (summary.packets == 0) return ""
        val parts = mutableListOf("${summary.packets} packet" + if (summary.packets == 1) "" else "s")
        parts += if (summary.problems == 0) "no problems" else "${summary.problems} with a problem"
        if (!showInside && summary.hiddenInside > 0) parts += "${summary.hiddenInside} inside one capability hidden"
        return parts.joinToString(" · ")
    }

    /** The version sheet's rows, and what it has marked. */
    val versionOptions: List<String> = Version.values().map { it.option }
    fun versionsMarked(versions: Set<Version>): Set<String> = versions.map { it.option }.toSet()

    /** The versions a marked set means; both marked is the same as none marked, so it is stored as none. */
    fun versionsOf(marked: Set<String>): Set<Version> {
        val chosen = Version.values().filter { it.option in marked }.toSet()
        return if (chosen.size == Version.values().size) emptySet() else chosen
    }

    /** The number on the toolbar's version button: how many versions are narrowed to (zero when none or both). */
    fun versionBadge(versions: Set<Version>): Int = if (versions.size == Version.values().size) 0 else versions.size

    /** The sheet's options: the two choices, then every topic the log holds. */
    fun options(topics: List<String>): List<String> = listOf(PROBLEMS_ONLY, SHOW_INSIDE) + topics

    /** What the sheet has marked: the choices that are on, and the chosen topics. */
    fun marked(choice: Choice): Set<String> =
        choice.topics + listOfNotNull(PROBLEMS_ONLY.takeIf { choice.problemsOnly }, SHOW_INSIDE.takeIf { choice.showInside })

    /** The choice a marked set means. */
    fun choiceOf(marked: Set<String>): Choice =
        Choice(marked - PROBLEMS_ONLY - SHOW_INSIDE, PROBLEMS_ONLY in marked, SHOW_INSIDE in marked)

    /** The number on the toolbar's filter button: the topics narrowed to (none when every topic is chosen) plus Only problems. */
    fun badge(choice: Choice, knownTopics: Set<String>): Int {
        val narrowed = if (choice.topics.isEmpty() || choice.topics.containsAll(knownTopics)) 0 else choice.topics.size
        return narrowed + if (choice.problemsOnly) 1 else 0
    }
}
