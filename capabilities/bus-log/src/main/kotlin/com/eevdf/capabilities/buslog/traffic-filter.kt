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

    /** The bus's version as the row shows it: v1 is the old bus with its events, v2 is the network. */
    const val V1 = "v1"
    const val V2 = "v2"

    /** What a row is (7.98.15), in the words of a network: a packet to one receiver, a packet to a group, or a connection. An event is the old bus. */
    enum class Kind(val option: String) {
        EVENT("$V1 · Events"),
        UNICAST("$V2 · Unicast"),
        MULTICAST("$V2 · Multicast"),
        SOCKET("$V2 · Sockets"),
    }

    fun kindOf(record: BusRecord): Kind = when {
        record.multicast != null -> Kind.MULTICAST
        record.packet == null -> Kind.EVENT
        record.packet?.let { it.socketCount > 0 } == true -> Kind.SOCKET
        else -> Kind.UNICAST
    }

    /** A socket that works: no message was sent, so it is in the Map and not here, unless the person watches it ([watched], as the log names it). */
    fun isQuietSocket(record: BusRecord, watched: Set<String>): Boolean =
        kindOf(record) == Kind.SOCKET && !isProblem(record) && record.topicName !in watched

    /** What the filter sheet has chosen: [topics] empty means every topic; [kinds] empty means all of them; [watched]: the sockets that are watched. */
    class Choice(
        val topics: Set<String> = emptySet(), val problemsOnly: Boolean = false, val showInside: Boolean = false,
        val kinds: Set<Kind> = emptySet(), val watched: Set<String> = emptySet(),
    )

    /** The counts of a time window: all packets, the packets and sockets with a problem, and routine local ones left out of the list. */
    class Summary(val packets: Int, val problems: Int, val hiddenInside: Int)

    private const val WINDOW_MILLIS = 5 * 60 * 1000L

    /** Did this row not go through? A packet by its result; any other row by the lost/stopped/failed hop its text records. */
    fun isProblem(record: BusRecord): Boolean =
        record.multicast?.let { it.refused != null || it.members.any { m -> m.result != PacketResult.OK } }
            ?: record.packet?.let { it.result != PacketResult.OK } ?: TrafficNote.of(record.payload).isNotEmpty()

    private fun isRoutineInside(record: BusRecord): Boolean =
        record.packet?.let { it.local && it.result == PacketResult.OK } ?: false

    fun visible(records: List<BusRecord>, choice: Choice): List<BusRecord> = records.filter { record ->
        !isQuietSocket(record, choice.watched) &&
            (choice.kinds.isEmpty() || kindOf(record) in choice.kinds) &&
            (choice.topics.isEmpty() || record.topicName in choice.topics) &&
            (!choice.problemsOnly || isProblem(record)) &&
            (choice.showInside || !isRoutineInside(record))
    }

    /** The counts for the last five minutes up to [nowMs]. */
    fun summary(records: List<BusRecord>, nowMs: Long): Summary {
        val recent = records.filter { kindOf(it) != Kind.EVENT && it.timestampMs >= nowMs - WINDOW_MILLIS }
        val packets = recent.filter { kindOf(it) != Kind.SOCKET }
        return Summary(packets.size, recent.count { isProblem(it) }, packets.count { isRoutineInside(it) })
    }

    /** The summary row's second line, or empty when nothing was sent and nothing failed in the window. */
    fun summaryText(summary: Summary, showInside: Boolean): String {
        if (summary.packets == 0 && summary.problems == 0) return ""
        val parts = mutableListOf("${summary.packets} packet" + if (summary.packets == 1) "" else "s")
        parts += if (summary.problems == 0) "no problems" else "${summary.problems} with a problem"
        if (!showInside && summary.hiddenInside > 0) parts += "${summary.hiddenInside} inside one capability hidden"
        return parts.joinToString(" · ")
    }

    /** The rows of the layers button's sheet, and what it has marked. */
    val kindOptions: List<String> = Kind.values().map { it.option }
    fun kindsMarked(kinds: Set<Kind>): Set<String> = kinds.map { it.option }.toSet()

    /** The kinds a marked set means; all marked is the same as none marked, so it is stored as none. */
    fun kindsOf(marked: Set<String>): Set<Kind> {
        val chosen = Kind.values().filter { it.option in marked }.toSet()
        return if (chosen.size == Kind.values().size) emptySet() else chosen
    }

    /** The number on the layers button: how many kinds are narrowed to (zero when none or all). */
    fun kindBadge(kinds: Set<Kind>): Int = if (kinds.size == Kind.values().size) 0 else kinds.size

    /** What an empty list says. */
    fun emptyText(hasRecords: Boolean, kinds: Set<Kind>): String = when {
        !hasRecords -> "No events yet"
        kinds == setOf(Kind.SOCKET) -> "No socket has a problem. All sockets are in the Map."
        else -> "Nothing matches the filter"
    }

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
