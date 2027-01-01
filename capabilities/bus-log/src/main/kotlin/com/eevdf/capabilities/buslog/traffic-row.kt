package com.eevdf.capabilities.buslog

import com.eevdf.kernel.eventbus.BusRecord
import com.eevdf.kernel.eventbus.MulticastInfo
import com.eevdf.kernel.eventbus.PacketInfo
import com.eevdf.kernel.eventbus.PacketResult
import com.eevdf.capabilities.designsystem.screens.RowTone

/**
 * The words of one Traffic row (7.47.0): the title, the metric line, the extra line and the note for a problem. A packet row says in
 * plain words how the packet ended, how long it took and who sent it to whom, with no file paths (the files are for the detail
 * view); a bus event keeps what it always showed. The second line of a v2 row starts with its kind: Unicast, Multicast or Socket (7.98.15). Pure: a record in, text out.
 */
object TrafficRowText {

    /** The row's four texts; [info] is the short extra line, [note] is empty unless something needs attention. */
    class Row(val title: String, val metric: String, val info: String, val note: String, val tone: RowTone = RowTone.NONE)

    /** Every packet has the same filled circle; its colour ([toneOf]) says how the reply went. An event (bus v1) has the hollow one. */
    private const val DOT = "●"
    private const val BUS_EVENT = "○"
    private const val INFO_LIMIT = 80
    internal val ignored = Regex("\\(ignored fields: ([^)]*)\\)")

    fun of(record: BusRecord, receiverCount: Int?): Row {
        record.multicast?.let { return multicast(record, it) }
        val packet = record.packet ?: return busEvent(record, receiverCount)
        if (packet.socketCount > 0) return Row(
            title = "$DOT ${TrafficFilter.V2} ${MessageName.of(record)}",
            metric = "Socket · ${word(packet.result)} · ${String.format(java.util.Locale.ROOT, "%,d", packet.socketCount)} ${if (packet.result == PacketResult.OK) "asked" else "times"} · ${route(packet)}",
            info = compact(packet.request),
            note = if (packet.result == PacketResult.OK) "" else "${where(packet.problemHop)}: ${packet.reply}",
            tone = toneOf(packet.result),
        )
        return Row(
            title = "$DOT ${TrafficFilter.V2} ${MessageName.of(record)}",
            metric = "Unicast · ${word(packet.result)}${if (packet.repeatOf > 0) " · repeat" else ""}${if (packet.attempt > 1) " · retry ${packet.attempt}" else ""} · ${packet.elapsedMillis} ms · ${route(packet)}",
            info = compact(packet.request),
            note = note(packet),
            tone = toneOf(packet.result),
        )
    }

    /** One multicast send (7.65.0): `Multicast 3 of 3`, the members that did not get their copy in the note, orange when some missed, red when refused. */
    private fun multicast(record: BusRecord, m: MulticastInfo): Row {
        val missed = m.members.filter { it.result != PacketResult.OK }
        val got = m.members.size - missed.size
        val state = when {
            m.refused == PacketResult.BUSY -> "Busy"
            m.refused != null -> "Not allowed"
            m.members.isEmpty() -> "no members"
            else -> "$got of ${m.members.size}"
        }
        val note = when {
            m.refused == PacketResult.BUSY -> "Busy: too many sends of ${m.name} are still being delivered"
            m.refused != null -> "Not allowed: ${m.fromService} is not the declared publisher of ${m.name}"
            missed.isEmpty() -> ""
            else -> "${missed.size} did not get it: " + missed.joinToString(", ") { "${it.service} (${word(it.result).lowercase()})" }
        }
        return Row(
            title = "$DOT ${TrafficFilter.V2} ${MessageName.of(record)}",
            metric = "Multicast · $state · ${m.elapsedMillis} ms · ${m.fromService}",
            info = compact(m.request),
            note = note,
            tone = when { m.refused == PacketResult.BUSY -> RowTone.ATTENTION; m.refused != null -> RowTone.PROBLEM; missed.isNotEmpty() -> RowTone.ATTENTION; else -> RowTone.OK },
        )
    }

    private fun busEvent(record: BusRecord, receiverCount: Int?): Row {
        val to = receiverCount?.let { " → $it receiver" + if (it == 1) "" else "s" }.orEmpty()
        return Row(
            title = "$BUS_EVENT ${TrafficFilter.V1} ${record.topicName}",
            metric = "by ${record.publisherId}$to",
            info = record.payload.ifBlank { "(no payload)" },
            note = TrafficNote.of(record.payload),
            tone = if (TrafficNote.of(record.payload).isEmpty()) RowTone.EVENT else RowTone.ATTENTION,
        )
    }

    /** The result as the row shows it: the dot and the word, for example `● No answer` (the dot is coloured by [toneOf]). */
    fun status(result: PacketResult) = "$DOT ${word(result)}"

    /** How a reply is coloured: green when it worked, orange when it needs attention, red when it failed or was refused. */
    fun toneOf(result: PacketResult): RowTone = when (result) {
        PacketResult.OK -> RowTone.OK
        PacketResult.BUSY, PacketResult.NO_ANSWER, PacketResult.UNRECOGNIZED, PacketResult.MALFORMED, PacketResult.NO_ROUTE, PacketResult.INCOMPATIBLE -> RowTone.ATTENTION
        PacketResult.DENIED, PacketResult.UNAVAILABLE, PacketResult.FAILED -> RowTone.PROBLEM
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
        PacketResult.INCOMPATIBLE -> "Incompatible"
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
            PacketResult.NO_ANSWER -> if (packet.problemHop == null) "Timed out before sending: ${reason.removePrefix("timed out: ")}" else "Lost at $where: entered, never answered"
            PacketResult.NO_ROUTE -> "No route at $where"
            PacketResult.DENIED -> "Not allowed by $where"
            PacketResult.UNAVAILABLE -> "${packet.toService} is quarantined (stopped at $where)"
            PacketResult.FAILED -> if (packet.problemHop == null) "Failed before sending: $reason" else "Failed at $where: $reason"
            PacketResult.BUSY, PacketResult.UNRECOGNIZED, PacketResult.MALFORMED -> reason
            PacketResult.INCOMPATIBLE -> incompatible(packet)
        }
    }

    /** Which versions the two sides speak, for the note line: `Peer speaks v3, v4; this packet is v2`. */
    fun incompatible(packet: PacketInfo): String {
        val peer = packet.peerSpeaks.joinToString(", ") { "v$it" }.ifEmpty { "another version" }
        return "Peer speaks $peer; this packet is v${packet.busVersion}"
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
