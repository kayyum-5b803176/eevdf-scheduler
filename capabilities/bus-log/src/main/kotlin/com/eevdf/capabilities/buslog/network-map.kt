package com.eevdf.capabilities.buslog

import com.eevdf.capabilities.buslog.PacketSheet.Part
import com.eevdf.kernel.network.LevelStats
import com.eevdf.kernel.network.Priority
import com.eevdf.kernel.network.ResourceProfile
import com.eevdf.kernel.network.RouteStats
import com.eevdf.kernel.network.SocketState
import com.eevdf.kernel.network.SocketStats
import com.eevdf.kernel.supervisor.CapabilityHealth
import com.eevdf.kernel.supervisor.HealthMonitor
import com.eevdf.capabilities.designsystem.screens.RowTone

/**
 * The Map tab as a network monitor (7.50.0): the core and each capability's router as a three-line row, and for each router a sheet
 * with its switches, nodes and sockets and their counters. A socket is on the router and switch that answer it (7.98.15). Pure: counters in, rows and parts out. Counters run from the start of the app.
 */
object NetworkMap {

    enum class Level { OK, ATTENTION, PROBLEM }

    /** One row of the list; [service] is empty for the core. */
    class Row(val service: String, val title: String, val kind: String, val metric: String, val info: String, val note: String, val level: Level)

    class NodeStat(val name: String, val received: Long, val failed: Long, val lost: Long, val malformed: Long) {
        val troubled: Boolean get() = failed + lost + malformed > 0
    }

    class SwitchStat(val name: String, val received: Long, val dropped: Long, val nodes: List<NodeStat>, val sockets: List<SocketStats> = emptyList())

    /** Everything one capability's router knows, joined from the kernel's counters. */
    class RouterStat(
        val service: String, val received: Long, val refused: Long, val busy: Long, val queued: Int,
        val switches: List<SwitchStat>, val profile: ResourceProfile, val quarantined: Boolean, val failuresInARow: Int,
    ) {
        val nodes: Int get() = switches.sumOf { it.nodes.size }
        val sockets: List<SocketStats> get() = switches.flatMap { it.sockets }
        val namedSwitches: Int get() = switches.count { it.name.isNotEmpty() }
        val nodeFailed: Long get() = switches.sumOf { s -> s.nodes.sumOf { it.failed } }
        val nodeLost: Long get() = switches.sumOf { s -> s.nodes.sumOf { it.lost } }
        val nodeMalformed: Long get() = switches.sumOf { s -> s.nodes.sumOf { it.malformed } }
        val reasons: List<String>
            get() = listOfNotNull(
                "$busy refused as busy".takeIf { busy > 0 },
                "$queued waiting".takeIf { queued > 0 },
                "$nodeFailed failed".takeIf { nodeFailed > 0 },
                "$nodeLost never answered".takeIf { nodeLost > 0 },
                "$nodeMalformed bad requests".takeIf { nodeMalformed > 0 },
            ) + socketRows(sockets).filter { it.note.isNotEmpty() }.map { "${it.title.removePrefix("$DOT ")}: ${it.note}" }
        val level: Level
            get() = when {
                quarantined || sockets.any { it.state != SocketState.READY } -> Level.PROBLEM
                reasons.isNotEmpty() -> Level.ATTENTION
                else -> Level.OK
            }
    }

    class CoreStat(val passed: Long, val refused: Long, val routers: List<RouterStat>)

    /** Joins the kernel's hop counters, node counters, manifest profiles and health into one model. */
    fun build(
        levels: List<LevelStats>, nodes: List<RouteStats>, profile: (String) -> ResourceProfile, health: Map<String, HealthMonitor.Status>,
        sockets: List<SocketStats> = emptyList(),
    ): CoreStat {
        val core = levels.firstOrNull { it.name == "core" }
        val services = (levels.mapNotNull { it.name.substringBefore("/", "").takeIf { s -> s.isNotEmpty() && it.name != "core" } } +
            nodes.map { it.address.substringBefore('.') } + sockets.map { it.service }).toSortedSet()
        val routers = services.map { service ->
            val router = levels.firstOrNull { it.name == "$service/manifest.kt" }
            val switchLevels = levels.filter { it.name.startsWith("$service/") && it.name.endsWith("-switch.kt") }
                .associateBy { it.name.split("/").getOrElse(1) { "" } }
            val mine = nodes.filter { it.address.substringBefore('.') == service }.map { stat ->
                stat.folder to NodeStat(stat.address.substringAfter('.'), stat.received, stat.failed, stat.lost, stat.malformed)
            }
            val plugged = sockets.filter { it.service == service }.groupBy { it.folder }
            val switchNames = (switchLevels.keys + mine.map { it.first } + plugged.keys).toSortedSet()
            val status = health[service]
            RouterStat(
                service = service, received = router?.received ?: 0, refused = router?.dropped ?: 0, busy = router?.busy ?: 0, queued = router?.queued ?: 0,
                switches = switchNames.map { name ->
                    SwitchStat(name, switchLevels[name]?.received ?: 0, switchLevels[name]?.dropped ?: 0, mine.filter { it.first == name }.map { it.second }.sortedBy { it.name }, plugged[name].orEmpty())
                },
                profile = profile(service),
                quarantined = status?.health == CapabilityHealth.UNAVAILABLE,
                failuresInARow = status?.consecutiveFailures ?: 0,
            )
        }
        return CoreStat((core?.received ?: 0) - (core?.dropped ?: 0), core?.dropped ?: 0, routers)
    }

    // ── The list ──────────────────────────────────────────────────────────

    /** The core first, then the routers with problems, then the rest by name. */
    fun rows(model: CoreStat): List<Row> {
        val routers = model.routers.sortedWith(compareBy({ -it.level.ordinal }, { it.service }))
        val switches = model.routers.sumOf { it.namedSwitches }
        val coreRow = Row(
            "", "$DOT core", "core", "${model.passed} passed · ${model.refused} refused",
            "${plural(model.routers.size, "router")} · ${plural(switches, "switch", "switches")} · ${plural(model.routers.sumOf { it.nodes }, "node")}${sockets(model.routers.sumOf { it.sockets.size })}", "",
            if (model.refused > 0) Level.ATTENTION else Level.OK,
        )
        return listOf(coreRow) + routers.map { router ->
            val metric = if (router.quarantined) "quarantined"
            else "${router.received} in · ${router.refused} refused · ${router.queued} waiting"
            val priority = when (router.profile.priority) {
                Priority.CRITICAL -> " · critical"
                Priority.BULK -> " · bulk, ${router.profile.maxConcurrent} at once"
                Priority.NORMAL -> ""
            }
            Row(
                router.service, "$DOT ${router.service}", "router", metric,
                "${plural(router.namedSwitches, "switch", "switches")} · ${plural(router.nodes, "node")}${sockets(router.sockets.size)}$priority",
                when {
                    router.quarantined -> "Quarantined after ${router.failuresInARow} failures in a row: the core refuses its packets"
                    else -> router.reasons.joinToString(" · ")
                },
                router.level,
            )
        }
    }

    // ── The sheets ────────────────────────────────────────────────────────

    fun routerSheet(router: RouterStat): List<Part> {
        val out = mutableListOf<Part>()
        out += Part.Title(router.service)
        out += Part.Note(if (router.quarantined) "$DOT Quarantined: ${router.failuresInARow} failures in a row" else "$DOT Available", toneOf(router.level))
        out += Part.Line("Router", "${router.received} in · ${router.refused} refused · ${router.queued} waiting")
        out += Part.Line(
            "Priority",
            when (router.profile.priority) {
                Priority.CRITICAL -> "critical (never queued or refused)"
                Priority.NORMAL -> "normal"
                Priority.BULK -> "bulk (waits behind the others)"
            },
        )
        out += Part.Line("Slots", "${router.profile.maxConcurrent} at once · ${router.profile.queue} waiting")
        if (router.reasons.isNotEmpty()) out += Part.Note(router.reasons.joinToString(" · "))
        for (switch in router.switches) {
            out += Part.Rule
            out += Part.Label(
                if (switch.name.isEmpty()) "Top folder (no switch)" else "Switch ${switch.name} · ${switch.received} in · ${switch.dropped} dropped",
            )
            for (node in switch.nodes) {
                out += Part.Line(
                    (if (node.troubled) "$DOT " else "") + node.name,
                    "${node.received} got · ${node.failed} failed · ${node.lost} lost" + if (node.malformed > 0) " · ${node.malformed} bad" else "",
                    if (node.troubled) RowTone.ATTENTION else RowTone.NONE,
                )
            }
            for (socket in switch.sockets) {
                val row = socketRows(listOf(socket)).single()
                out += Part.Line(
                    (if (row.level != Level.OK) "$DOT " else "") + socket.address.substringAfter('.'),
                    "socket · ${number(socket.lines.sumOf { it.asked })} asked · ${number(socket.lines.sumOf { it.failed })} failed",
                    if (row.level != Level.OK) toneOf(row.level) else RowTone.NONE,
                )
            }
        }
        return out
    }

    fun coreSheet(model: CoreStat): List<Part> {
        val out = mutableListOf<Part>()
        out += Part.Title("core")
        out += Part.Note("$DOT Joins every capability's router", if (model.refused > 0) RowTone.ATTENTION else RowTone.OK)
        out += Part.Line("Passed", "${model.passed}")
        out += Part.Line("Refused", "${model.refused}")
        out += Part.Rule
        out += Part.Label("Routers")
        for (router in model.routers.sortedBy { it.service }) {
            out += Part.Line((if (router.level != Level.OK) "$DOT " else "") + router.service, "${router.received} in · ${router.refused} refused", if (router.level != Level.OK) toneOf(router.level) else RowTone.NONE)
        }
        return out
    }

    // ── Sockets (7.98.0) ──────────────────────────────────────────────────

    /** One row for each socket: its state, how often it was asked, and by whom. Those with a problem first. */
    fun socketRows(sockets: List<SocketStats>): List<Row> = sockets.map { socket ->
        val slowest = socket.lines.maxOfOrNull { it.slowestMicros } ?: 0.0
        val problem = socket.lines.filter { it.failed > 0 }.maxByOrNull { it.failed }?.problem.orEmpty()
        Row(
            socket.address, "$DOT ${MessageName.of("net:${socket.address}")}", if (socket.watched) "socket, watched" else "socket",
            "${number(socket.lines.sumOf { it.asked })} asked · ${number(socket.lines.sumOf { it.failed })} failed · slowest ${millis(slowest)}",
            if (socket.lines.isEmpty()) "nobody is connected" else "from " + socket.lines.groupBy { it.fromService }.map { (from, l) -> "${owner(from)} ${number(l.sumOf { it.asked })}" }.joinToString(" · "),
            when (socket.state) {
                SocketState.MISSING -> "Nothing answers: the box was not started"
                SocketState.CLOSED -> "Closed, it tries again every 30 s: $problem"
                SocketState.READY -> if (problem.isEmpty()) "" else "Last problem: $problem"
            },
            when { socket.state != SocketState.READY -> Level.PROBLEM; problem.isNotEmpty() -> Level.ATTENTION; else -> Level.OK },
        )
    }.sortedWith(compareBy({ -it.level.ordinal }, { it.service }))

    /** Who asks, the last question and answer of each, and while it is watched every one of them, the newest first. */
    fun socketSheet(socket: SocketStats, time: (Long) -> String): List<Part> {
        val row = socketRows(listOf(socket)).single()
        val out = mutableListOf<Part>()
        out += Part.Title(row.title.removePrefix("$DOT "))
        out += Part.Note("$DOT " + when (socket.state) { SocketState.READY -> "Answers"; SocketState.MISSING -> "Missing"; SocketState.CLOSED -> "Closed" }, toneOf(row.level))
        out += Part.Line("Answered by", if (socket.folder.isEmpty()) socket.service else "${socket.service} › ${socket.folder}")
        if (row.note.isNotEmpty()) out += Part.Note(row.note, toneOf(row.level))
        for (line in socket.lines) {
            out += Part.Rule
            out += Part.Label("${owner(line.fromService)} · ${line.fromFile}")
            out += Part.Line("Asked", "${number(line.asked)} · ${number(line.failed)} failed", if (line.failed > 0) RowTone.ATTENTION else RowTone.NONE)
            out += Part.Line("Slowest", millis(line.slowestMicros))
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

    private fun owner(service: String) = MessageName.owners[service] ?: service
    private fun number(n: Long) = String.format(java.util.Locale.ROOT, "%,d", n)
    private fun millis(micros: Double) = String.format(java.util.Locale.ROOT, if (micros < 10) "%.4f ms" else "%.2f ms", micros / 1000)
    private const val SEEN_SHOWN = 60

    /** The sheet as plain text, for Copy. */
    fun text(parts: List<Part>): String = parts.joinToString("\n") {
        when (it) {
            is Part.Title -> it.text
            is Part.Label -> "\n${it.text}"
            is Part.Line -> "  ${it.label}  ${it.value}"
            is Part.Note -> it.text
            Part.Rule -> ""
        }
    }.trim()

    /** The one status circle of the Map and its sheets; its colour ([toneOf]) says whether the router is fine, needs attention or is out. */
    private const val DOT = "●"

    fun toneOf(level: Level): RowTone = when (level) { Level.OK -> RowTone.OK; Level.ATTENTION -> RowTone.ATTENTION; Level.PROBLEM -> RowTone.PROBLEM }

    private fun sockets(n: Int) = if (n == 0) "" else " · ${plural(n, "socket")}"

    private fun plural(n: Int, one: String, many: String = "${one}s") = if (n == 1) "1 $one" else "$n $many"
}
