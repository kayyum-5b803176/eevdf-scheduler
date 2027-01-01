package com.eevdf.capabilities.buslog

import com.eevdf.kernel.eventbus.BusRecord
import com.eevdf.kernel.eventbus.MulticastInfo
import com.eevdf.kernel.eventbus.PacketHop
import com.eevdf.kernel.eventbus.PacketInfo
import com.eevdf.kernel.eventbus.PacketResult
import com.eevdf.capabilities.designsystem.screens.RowTone

/**
 * What the sheet that opens when a Traffic row is tapped says (7.49.0), as a list of parts the screen draws one by one. The route is a
 * traceroute: one numbered line per hop (node, switch, router, core), each with its own name (never its whole path) and its time, and
 * the hops a stopped packet never reached. A bus event gets a shorter sheet. Pure: a record in, parts out.
 */
object PacketSheet {

    sealed class Part {
        class Title(val text: String) : Part()
        class Label(val text: String) : Part()
        /** [tone] colours the status circle in the label or the value, when there is one. */
        class Line(val label: String, val value: String, val tone: RowTone = RowTone.NONE) : Part()
        class Note(val text: String, val tone: RowTone = RowTone.NONE) : Part()
        object Rule : Part()
    }

    /** [sentAt] is the time the packet was sent, already formatted; [receiverCount] is for a bus event. */
    fun parts(record: BusRecord, receiverCount: Int?, sentAt: String): List<Part> {
        record.multicast?.let { return multicast(record, it, sentAt) }
        val packet = record.packet ?: return busEvent(record, receiverCount)
        val row = TrafficRowText.of(record, receiverCount)
        if (packet.socketCount > 0) return socket(record, packet, row, sentAt)
        val out = mutableListOf<Part>()
        out += Part.Title(MessageName.of(record))
        out += Part.Note(TrafficRowText.status(packet.result), TrafficRowText.toneOf(packet.result))
        out += Part.Line("From", packet.fromService)
        out += Part.Line("To", packet.toService)
        out += Part.Line("Sent", sentAt)
        out += Part.Line("Took", "${packet.elapsedMillis} ms")
        out += Part.Line("Kind", if (packet.local) "unicast, inside one capability" else "unicast, between capabilities")
        for ((label, value) in header(packet)) out += Part.Line(label, value)
        if (packet.busVersion > 0) out += Part.Line("Size", size(packet))
        if (packet.attempts > 1) out += Part.Line("Attempt", "${packet.attempt} of ${packet.attempts}")
        if (packet.key.isNotEmpty()) out += Part.Line("Key", packet.key)
        if (packet.repeatOf > 0) out += Part.Line("Repeat", "answered from memory (packet #${packet.repeatOf})")
        if (packet.local) out += Part.Note("Stayed inside ${packet.toService}: no router, no core and no quarantine check.")
        out += Part.Rule
        out += Part.Label("Route to ${MessageName.of(record)}")
        val route = route(packet)
        out += Part.Note(routeSummary(packet, route))
        for (hop in route) out += Part.Line("${hop.number}  ${hop.kind}  ${hop.name}", hop.time, hop.tone)
        out += Part.Label("Sent")
        out += Part.Note(sent(packet))
        out += Part.Label("Answer")
        out += Part.Note(answer(packet, row))
        TrafficRowText.ignored.find(packet.reply)?.let { out += Part.Note("The receiver ignored: ${it.groupValues[1]}") }
        return out
    }

    /** The sheet of a socket's row (7.98.0): the last question of this kind and its answer. All of them are in the Map. */
    private fun socket(record: BusRecord, packet: PacketInfo, row: TrafficRowText.Row, sentAt: String): List<Part> = listOf(
        Part.Title(MessageName.of(record)),
        Part.Note(TrafficRowText.status(packet.result), TrafficRowText.toneOf(packet.result)),
        Part.Line("From", packet.fromNode),
        Part.Line("To", TrafficRowText.where("${packet.toService}/${packet.toFolder}/")),
        Part.Line("Last", sentAt),
        Part.Line(if (packet.result == PacketResult.OK) "Asked" else "Times", "${packet.socketCount}"),
        Part.Line("Kind", "socket: connected once, then asked directly"),
        Part.Rule,
        Part.Label("Last question"), Part.Note(packet.request),
        Part.Label("Answer"), Part.Note(row.note.ifEmpty { packet.reply }),
        Part.Note("The Map tab shows this socket with everybody who asks it, and can keep every question."),
    )

    /** The sheet of a multicast send (7.65.0): who sent it, when, and one line for each member with how its copy ended. */
    private fun multicast(record: BusRecord, m: MulticastInfo, sentAt: String): List<Part> {
        val row = TrafficRowText.of(record, null)
        val out = mutableListOf<Part>()
        out += Part.Title(MessageName.of(record))
        out += Part.Note("● " + row.metric.substringAfter("Multicast · ").substringBefore(" · "), row.tone)
        out += Part.Line("From", m.fromService)
        out += Part.Line("Sent", sentAt)
        out += Part.Line("Took", "${m.elapsedMillis} ms")
        out += Part.Line("Kind", "multicast")
        out += Part.Line("Packet", "#${m.packetId}")
        if (m.sequence > 0) out += Part.Line("Number", "${m.sequence} from ${m.fromService}")
        out += Part.Rule
        out += Part.Label("Members")
        if (m.refused != null) out += Part.Note(row.note, row.tone)
        else if (m.members.isEmpty()) out += Part.Note("Nobody has joined ${m.address}.")
        m.members.forEachIndexed { index, member ->
            val ok = member.result == PacketResult.OK
            val base = if (ok) member.atMicros.ms() else "${TrafficRowText.status(member.result)}  ${member.atMicros.ms()}"
            val value = if (member.missedBefore > 0) "$base  (missed ${member.missedBefore} before)" else base
            out += Part.Line("${index + 1}  ${member.service}", value, if (ok) RowTone.NONE else TrafficRowText.toneOf(member.result))
        }
        out += Part.Label("Sent")
        out += Part.Note(m.request.trim().ifEmpty { "Nothing" }.take(REQUEST_LIMIT))
        return out
    }

    private fun busEvent(record: BusRecord, receiverCount: Int?): List<Part> {
        val out = mutableListOf<Part>()
        out += Part.Title(record.topicName)
        out += Part.Line("Sent by", record.publisherId)
        receiverCount?.let { out += Part.Line("Receivers", "$it") }
        TrafficNote.of(record.payload).takeIf { it.isNotEmpty() }?.let { out += Part.Note(it) }
        out += Part.Label("Payload")
        out += Part.Note(record.payload.ifBlank { "(no payload)" })
        return out
    }

    /** One line of the route, as a traceroute shows it: the hop's number, what it is, its own name (never its whole path) and its time. */
    class RouteHop(
        val number: Int, val kind: String, val name: String, val time: String, val reached: Boolean, val stopped: Boolean,
        val tone: RowTone = RowTone.NONE,
    )

    /**
     * The route as a traceroute: the sending file, then every hop the packet reached, then the hops it should have reached and did not
     * (`not reached`), so a stop is seen against the whole way. A hop that held the packet and never answered shows `* * *`.
     */
    fun route(packet: PacketInfo): List<RouteHop> {
        val out = mutableListOf<RouteHop>()
        fun add(kind: String, name: String, time: String, reached: Boolean, stopped: Boolean = false, tone: RowTone = RowTone.NONE) =
            out.add(RouteHop(out.size + 1, kind, name, time, reached, stopped, tone))
        val from = packet.fromNode.split("/")
        add("node", from.last(), 0L.ms(), reached = true)
        for (hop in packet.hops) {
            val kind = kindOf(hop)
            val problem = hop.state == "STOPPED" || hop.state == "FAILED"
            val lost = hop.state == "ENTERED" && hop === packet.hops.last()
            val ran = if (kind == "NODE" && hop.heldMicros >= 0) " · ran ${hop.heldMicros.ms()}" else ""
            val time = when {
                lost -> "* * *"
                problem -> "${hop.atMicros.ms()}$ran  ${problemWord(packet.result, hop.state)}"
                else -> "${hop.atMicros.ms()}$ran"
            }
            // A stopped hop is coloured by how the packet ended; a hop that failed on a packet that still got an answer is red.
            val tone = if (!problem) RowTone.NONE else if (hop.state == "FAILED") RowTone.PROBLEM else TrafficRowText.toneOf(packet.result).takeIf { it != RowTone.OK } ?: RowTone.PROBLEM
            add(kind.lowercase(), leaf(hop.name, kind), time, reached = true, stopped = problem || lost, tone = tone)
        }
        for ((kind, name) in expected(packet).drop(out.size)) add(kind, name, "not reached", reached = false)
        return out
    }

    /** The whole way the packet should go: sender node, its folder switch, its router and the core, then the destination's. */
    private fun expected(packet: PacketInfo): List<Pair<String, String>> {
        val from = packet.fromNode.split("/")
        val path = mutableListOf("node" to from.last())
        if (from.size == 3) path += "switch" to from[1]
        if (!packet.local) {
            path += "router" to packet.fromService
            path += "core" to "core"
            path += "router" to packet.toService
        }
        if (packet.toFolder.isNotEmpty() && !(packet.local && from.size == 3 && from[1] == packet.toFolder)) path += "switch" to packet.toFolder
        path += "node" to packet.endpoint
        return path
    }

    private fun routeSummary(packet: PacketInfo, route: List<RouteHop>): String {
        val stopAt = route.firstOrNull { it.stopped }
        return if (stopAt != null) "stopped at hop ${stopAt.number} · ${packet.elapsedMillis} ms" else "${route.count { it.reached }} hops · ${packet.elapsedMillis} ms"
    }

    private fun kindOf(hop: PacketHop): String = hop.kind.ifEmpty {
        when {
            hop.name == "core" -> "CORE"
            hop.name.endsWith("manifest.kt") -> "ROUTER"
            hop.name.endsWith("-switch.kt") -> "SWITCH"
            else -> "NODE"
        }
    }

    /** A hop's own name: the folder for a switch, the capability for a router, the file for a node. */
    private fun leaf(name: String, kind: String): String {
        val parts = name.split("/")
        return when (kind) {
            "SWITCH" -> parts.getOrElse(1) { parts.first() }
            "ROUTER" -> parts.first()
            "CORE" -> "core"
            else -> parts.last()
        }
    }

    /** Microseconds as a traceroute shows them: `0.05 ms` for the quick hops, whole milliseconds from 10 ms. */
    private fun Long.ms(): String = when {
        this < 0 -> "—"
        this < 10_000 -> String.format(java.util.Locale.ROOT, "%.2f ms", this / 1000.0)
        else -> "${this / 1000} ms"
    }

    private fun problemWord(result: PacketResult, state: String): String = when {
        state == "FAILED" -> "● failed"
        else -> when (result) {
            PacketResult.DENIED -> "● denied"
            PacketResult.UNAVAILABLE -> "● unavailable"
            PacketResult.BUSY -> "● busy"
            PacketResult.NO_ROUTE -> "● no route"
            PacketResult.UNRECOGNIZED -> "● not recognized"
            PacketResult.INCOMPATIBLE -> "● incompatible"
            else -> "● stopped"
        }
    }

    /** The header the packet carried, one short row each (7.58.1: one long row squeezed its own label away); none for a row recorded without one. */
    fun header(packet: PacketInfo): List<Pair<String, String>> {
        if (packet.busVersion <= 0) return emptyList()
        return listOf(
            "Bus version" to "v${packet.busVersion}",
            "Schema" to "${packet.schema.coerceAtLeast(1)}",
            "Packet" to "#${packet.packetId}",
            "Hops allowed" to "${packet.hopsAllowed}",
            "Time allowed" to "${packet.deadlineMillis} ms",
        )
    }

    /** What the packet would weigh as bytes (7.58.2): its size when it is flat fields, "no payload" when it carries nothing, otherwise a typed object that cannot be written as bytes yet. */
    fun size(packet: PacketInfo): String = when {
        packet.encodedBytes > 0 -> "${packet.encodedBytes} bytes encoded"
        isEmpty(packet.request) -> "no payload"
        else -> "typed object, can't leave this app yet"
    }

    /** Is [request], as the log writes it, a request that carries nothing? */
    fun isEmpty(request: String): Boolean = request.trim().let { it.isEmpty() || it == "Unit" || it == "kotlin.Unit" }

    private fun sent(packet: PacketInfo): String {
        val flat = packet.request.trim()
        return if (flat.isEmpty() || flat == "{}" || flat == "Unit" || flat == "kotlin.Unit") "Nothing" else flat.take(REQUEST_LIMIT)
    }

    private fun answer(packet: PacketInfo, row: TrafficRowText.Row): String {
        if (packet.result != PacketResult.OK) {
            return when (packet.result) {
                PacketResult.INCOMPATIBLE -> "${TrafficRowText.incompatible(packet)}. Nothing was delivered."
                PacketResult.NO_ANSWER -> if (packet.problemHop == null) row.note else "None. The packet reached ${packet.problemHop?.substringAfterLast("/") ?: "the node"} and never came back."
                else -> row.note
            }
        }
        val value = packet.reply.replace(TrafficRowText.ignored, "").trim()
        return if (value.isEmpty() || value == "Unit" || value == "kotlin.Unit") "Done (no value)" else value.take(REQUEST_LIMIT)
    }

    private const val REQUEST_LIMIT = 400
}
