package com.eevdf.capabilities.buslog

import com.eevdf.capabilities.buslog.NetworkMap.Level
import com.eevdf.capabilities.buslog.PacketSheet.Part
import com.eevdf.kernel.network.LineStats
import com.eevdf.kernel.network.SocketState
import com.eevdf.kernel.network.SocketStats

/**
 * The Sockets tab (7.98.16): who is connected to whom and whether the line is open. A packet is something that happened, so it has a time and is
 * in Traffic; a socket is something that exists, so it has a state and counters and is here, and nowhere else. Pure: counters in, rows and
 * parts out.
 */
object SocketsView {

    /** One connection: one capability that asks ([from], empty when nobody is connected) and one box ([address]). */
    class Row(val address: String, val from: String, val title: String, val state: String, val route: String, val metric: String, val note: String, val level: Level)

    /** Those with a problem first, then by name. */
    fun rows(sockets: List<SocketStats>): List<Row> = sockets.flatMap { socket ->
        socket.lines.groupBy { it.fromService }.ifEmpty { mapOf("" to emptyList()) }.map { (from, lines) -> row(socket, from, lines) }
    }.sortedWith(compareBy({ -it.level.ordinal }, { it.title }, { it.from }))

    private fun row(socket: SocketStats, from: String, lines: List<LineStats>): Row {
        val problem = lines.filter { it.failed > 0 }.maxByOrNull { it.failed }?.problem.orEmpty()
        val route = when (from) {
            "" -> "nobody → ${socket.service}"
            socket.service -> "inside $from"
            else -> "$from → ${socket.service}"
        }
        return Row(
            socket.address, from, "$DOT ${MessageName.of("net:${socket.address}")}", word(socket), route,
            "${number(lines.sumOf { it.asked })} asked · ${number(lines.sumOf { it.failed })} failed · slowest ${millis(lines.maxOfOrNull { it.slowestMicros } ?: 0.0)}",
            when (socket.state) {
                SocketState.MISSING -> "Nothing answers: the box was not started"
                SocketState.CLOSED -> if (problem.isEmpty()) "It tries again every 30 s" else "$problem · tries again every 30 s"
                SocketState.READY -> if (problem.isEmpty()) "" else "Last problem: $problem"
            },
            when { socket.state != SocketState.READY -> Level.PROBLEM; problem.isNotEmpty() -> Level.ATTENTION; else -> Level.OK },
        )
    }

    /** What the first row of Traffic says about the sockets; empty when they are fine. */
    fun warning(rows: List<Row>): String = when (val n = rows.count { it.level != Level.OK }) {
        0 -> ""
        1 -> "1 socket has a problem: see Sockets"
        else -> "$n sockets have a problem: see Sockets"
    }

    /** The folders of each capability that answer a socket; one that nothing answers yet is no box. */
    fun boxes(sockets: List<SocketStats>): Map<String, Set<String>> =
        sockets.filter { it.state != SocketState.MISSING }.groupBy({ it.service }, { it.folder }).mapValues { it.value.toSet() }

    /** Who asks, the last question and answer of each, and while it is watched every one of them, the newest first. */
    fun sheet(socket: SocketStats, time: (Long) -> String): List<Part> {
        val rows = rows(listOf(socket))
        val out = mutableListOf<Part>()
        out += Part.Title(rows.first().title.removePrefix("$DOT "))
        out += Part.Note("$DOT ${word(socket)}", NetworkMap.toneOf(rows.first().level))
        out += Part.Line("Answered by", if (socket.folder.isEmpty()) socket.service else "${socket.service} › ${socket.folder}")
        for (row in rows) if (row.note.isNotEmpty()) out += Part.Note(row.note, NetworkMap.toneOf(row.level))
        for (line in socket.lines) {
            out += Part.Rule
            out += Part.Label("${line.fromService} · ${line.fromFile}")
            val asked = "${number(line.asked)} · ${number(line.failed)} failed"
            out += if (line.failed > 0) Part.Line("Asked", asked, NetworkMap.toneOf(Level.ATTENTION)) else Part.Line("Asked", asked)
            out += Part.Line("Slowest", millis(line.slowestMicros))
            if (line.problemAtMs > 0) out += Part.Line("Last problem", time(line.problemAtMs))
            if (line.question.isNotEmpty()) { out += Part.Line("Last question", line.question); out += Part.Line("Last answer", line.answer) }
        }
        val seen = socket.lines.flatMap { it.seen }.sortedByDescending { it.atMs }
        if (socket.watched) {
            out += Part.Rule
            out += Part.Label("Watched")
            if (seen.isEmpty()) out += Part.Note("Nothing asked yet. Open the page that uses it, then come back.")
        }
        for (one in seen.take(SEEN_SHOWN)) out += Part.Line("${time(one.atMs)}  ${one.question}", one.answer)
        return out
    }

    private fun word(socket: SocketStats) = when (socket.state) {
        SocketState.READY -> if (socket.watched) "open, watched" else "open"
        SocketState.CLOSED -> "closed"
        SocketState.MISSING -> "missing"
    }

    private fun number(n: Long) = String.format(java.util.Locale.ROOT, "%,d", n)
    private fun millis(micros: Double) = String.format(java.util.Locale.ROOT, if (micros < 10) "%.4f ms" else "%.2f ms", micros / 1000)
    private const val DOT = "●"
    private const val SEEN_SHOWN = 60
}
