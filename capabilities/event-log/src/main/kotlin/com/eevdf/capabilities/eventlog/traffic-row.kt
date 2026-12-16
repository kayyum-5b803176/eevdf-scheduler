package com.eevdf.capabilities.eventlog

import com.eevdf.kernel.eventbus.BusEventRecord
import com.eevdf.kernel.eventbus.PacketInfo
import com.eevdf.kernel.eventbus.PacketResult

/**
 * The words of one Traffic row (7.47.0): the title, the metric line, the extra line and the note for a problem. A packet row says in
 * plain words how the packet ended, how long it took and who sent it to whom, with no file paths (the files are for the detail
 * view); a bus event keeps what it always showed. Pure: a record in, text out.
 */
object TrafficRowText {

    /** The row's four texts; [info] is the short extra line, [note] is empty unless something needs attention. */
    class Row(val title: String, val metric: String, val info: String, val note: String)

    private const val GOOD = "●"
    private const val ATTENTION = "▲"
    private const val PROBLEM = "✕"
    private const val BUS_EVENT = "○"
    private const val INFO_LIMIT = 80
    internal val ignored = Regex("\\(ignored fields: ([^)]*)\\)")

    fun of(record: BusEventRecord, receiverCount: Int?): Row {
        val packet = record.packet ?: return busEvent(record, receiverCount)
        return Row(
            title = "${TrafficFilter.Version.V2.tag} ${glyph(packet.result)} ${packet.endpoint}",
            metric = "${word(packet.result)} · ${packet.elapsedMillis} ms · ${route(packet)}",
            info = compact(packet.request),
            note = note(packet),
        )
    }

    private fun busEvent(record: BusEventRecord, receiverCount: Int?): Row {
        val to = receiverCount?.let { " → $it receiver" + if (it == 1) "" else "s" }.orEmpty()
        return Row(
            title = "${TrafficFilter.Version.V1.tag} $BUS_EVENT ${record.topicName}",
            metric = "by ${record.publisherId}$to",
            info = record.payload.ifBlank { "(no payload)" },
            note = TrafficNote.of(record.payload),
        )
    }

    /** The result as the row shows it: the dot and the word, for example `▲ No answer`. */
    fun status(result: PacketResult) = "${glyph(result)} ${word(result)}"

    private fun glyph(result: PacketResult) = when (result) {
        PacketResult.OK -> GOOD
        PacketResult.BUSY, PacketResult.NO_ANSWER, PacketResult.UNRECOGNIZED, PacketResult.MALFORMED, PacketResult.NO_ROUTE -> ATTENTION
        PacketResult.DENIED, PacketResult.UNAVAILABLE, PacketResult.FAILED -> PROBLEM
    }

    private fun word(result: PacketResult) = when (result) {
        PacketResult.OK -> "Ok"
        PacketResult.BUSY -> "Busy"
        PacketResult.NO_ANSWER -> "No answer"
        PacketResult.UNRECOGNIZED -> "Not recognized"
        PacketResult.MALFORMED -> "Bad request"
        PacketResult.NO_ROUTE -> "No route"
        PacketResult.DENIED -> "Not allowed"
        PacketResult.UNAVAILABLE -> "Unavailable"
        PacketResult.FAILED -> "Failed"
    }

    private fun route(packet: PacketInfo) =
        if (packet.local) "inside ${packet.toService}" else "${packet.fromService} → ${packet.toService}"

    /** What was sent, on one short line; nothing for a request with no content. */
    private fun compact(request: String): String {
        val flat = request.replace(Regex("\\s+"), " ").trim()
        if (flat.isEmpty() || flat == "{}" || flat == "Unit" || flat == "kotlin.Unit") return ""
        return if (flat.length > INFO_LIMIT) flat.take(INFO_LIMIT - 1) + "…" else flat
    }

    /** The line in the warning color: where it stopped and why; for a packet that went through, only what the receiver ignored. */
    private fun note(packet: PacketInfo): String {
        val where = where(packet.problemHop)
        val reason = reasonOf(packet.reply)
        return when (packet.result) {
            PacketResult.OK -> ignored.find(packet.reply)?.let { "The receiver ignored: ${it.groupValues[1]}" }.orEmpty()
            PacketResult.NO_ANSWER -> "Lost at $where: entered, never answered"
            PacketResult.NO_ROUTE -> "No route at $where"
            PacketResult.DENIED -> "Not allowed by $where"
            PacketResult.UNAVAILABLE -> "${packet.toService} is quarantined (stopped at $where)"
            PacketResult.FAILED -> "Failed at $where: $reason"
            PacketResult.BUSY, PacketResult.UNRECOGNIZED, PacketResult.MALFORMED -> reason
        }
    }

    /** The network's note without its brackets and its leading label: `(busy: x)` becomes `x`. */
    private fun reasonOf(reply: String): String {
        val inner = reply.trim().removeSurrounding("(", ")")
        val label = Regex("^(busy|unrecognized|malformed|failed|unavailable|no route|denied by [^:]+|timed out after [^:]*)[: ]\\s*").find(inner)
        return (if (label != null) inner.removeRange(label.range) else inner).trim()
    }

    /** A hop's real file name as the capability and folder it is in: `a/b/b-switch.kt` is `a › b`, `a/manifest.kt` is `a`. */
    fun where(hop: String?): String {
        if (hop == null) return "an unknown hop"
        val parts = hop.split('/')
        return when {
            hop == "core" -> "core"
            parts.size == 2 -> parts[0]
            parts.size == 3 -> "${parts[0]} › ${parts[1]}"
            else -> hop
        }
    }
}
