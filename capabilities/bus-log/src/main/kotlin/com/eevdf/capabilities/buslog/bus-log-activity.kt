package com.eevdf.capabilities.buslog

import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.eevdf.capabilities.designsystem.output.FormSheet
import com.eevdf.capabilities.designsystem.output.OptionSheet
import com.eevdf.capabilities.designsystem.screens.ListRow
import com.eevdf.capabilities.designsystem.screens.ScreenActivity
import com.eevdf.capabilities.designsystem.screens.ScreenHandle
import com.eevdf.kernel.eventbus.BusRecord
import com.eevdf.kernel.eventbus.BusRoute
import com.eevdf.kernel.eventbus.EventBus
import com.eevdf.kernel.network.CoreRouter
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.inject.Inject
import com.eevdf.capabilities.designsystem.screens.RowTone

/**
 * Read-only diagnostic screen over the kernel bus, with three tabs of rows. The page is `assets/screens/bus-log.screen.yaml`; this
 * class binds its three lists and the toolbar (the filter button with its count, the sort button, Clear log and About in the overflow menu) and builds
 * no view.
 *
 *  - **Traffic** — every event and every packet, newest first unless sorted otherwise ([TrafficSort]), live, three lines each ([TrafficRowText], 7.47.0): the title and time;
 *    the metric (a packet: how it ended, how long it took, who sent it to whom; a bus event: the sender and its receivers); and what
 *    was sent. An orange line says where a packet stopped and why. Tap a row for its sheet ([PacketSheet]): the route, what was sent
 *    and the answer, with Copy.
 *  - **Map** — the packet network as a monitor ([NetworkMap], 7.50.0): the core and each capability's router, three lines each (what
 *    it is, how much came in, refused or waiting, and its size). A dot marks a router that is fine, needs attention or is
 *    quarantined. Tap one for its switches and nodes with their counters, and Show its traffic.
 *  - **Rules** — every topic with the senders and receivers its capabilities' manifests declare (asks and answers for a request),
 *    and a note on each topic whose manifests, live receivers or seen senders disagree. Read only: set at development.
 *
 * Reads [EventBus.log], [EventBus.routes] and [EventBus.health]: the bus's own diagnostic views, not a
 * [com.eevdf.kernel.eventbus.Topic] subscription — see this capability's manifest.kt for why that isn't a rule-3 exception.
 */
@AndroidEntryPoint
class BusLogActivity : ScreenActivity() {

    @Inject lateinit var bus: EventBus
    @Inject lateinit var net: CoreRouter

    override val screenName = "bus-log"

    private lateinit var screen: ScreenHandle

    /** Latest snapshot from [EventBus.log] — the full, unfiltered history. */
    private var allRecords: List<BusRecord> = emptyList()

    /**
     * Empty means "All". Deliberately a distinct state rather than "every known topic individually checked" — see
     * [showFilterSheet] for how the two get reconciled when they'd otherwise mean the same thing.
     */
    private val selectedTopics = mutableSetOf<String>()

    /** The two other choices of the filter sheet (7.48.0): only what did not go through; and the routine packets inside one capability. */
    private var problemsOnly = false
    private var showInside = false

    /** The bus versions the toolbar's layers button narrows to (7.56.0); empty means both, as the topics do. */
    private val selectedVersions = mutableSetOf<TrafficFilter.Version>()

    /** The order of the Traffic rows (7.77.3); newest first until the sort button changes it. */
    private var sort = TrafficSort.Choice()

    private fun choice() = TrafficFilter.Choice(selectedTopics.toSet(), problemsOnly, showInside, selectedVersions.toSet())

    private var currentTab = 0

    /** What the first row of Traffic says about the sockets now. */
    private var socketWarning = ""
    private val timeFormat = SimpleDateFormat("HH:mm:ss", Locale.getDefault())
    private val preciseTimeFormat = SimpleDateFormat("HH:mm:ss.SSS", Locale.getDefault())

    override fun onScreen(screen: ScreenHandle) {
        this.screen = screen
        MessageName.owners = bus.shortNames()
        screen.action("versions").onClick { showVersionSheet() }
        screen.action("filter").onClick { showFilterSheet() }
        screen.action("sort").onClick { showSortSheet() }
        screen.menuItem("clear").onClick { confirmClearLog() }
        screen.menuItem("about").onClick { showAbout() }
        screen.tabs.onSelect { currentTab = it }
        lifecycleScope.launch { repeatOnLifecycle(Lifecycle.State.STARTED) { followSockets() } }

        // repeatOnLifecycle so collection pauses/resumes with the Activity instead of leaking a live collector while backgrounded.
        // collectLatest + a short delay folds a burst of events into one redraw: the panels are rebuilt whole each time.
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                bus.log.collectLatest { records ->
                    delay(REFRESH_DELAY_MS)
                    allRecords = records
                    // A topic the filter is pinned to can fall out of the log entirely (buffer eviction, or Clear log) — pruning it
                    // here is what makes "fall back to All when nothing's left for this topic" happen, rather than leaving the
                    // user stuck on a permanently empty filtered view.
                    selectedTopics.retainAll(records.map { it.topicName }.toHashSet())
                    refresh()
                }
            }
        }
    }

    /** Sockets are not in the log, so nothing tells that their counters moved: looked at once a second while the page is open. */
    private suspend fun followSockets() {
        while (true) {
            delay(SOCKETS_LOOK_MS)
            val sockets = SocketsView.rows(net.sockets())
            if (SocketsView.warning(sockets) != socketWarning) refresh() else if (currentTab == SOCKETS_TAB) showSockets(sockets)
        }
    }

    // ── Clear log ────────────────────────────────────────────────────────────

    private fun confirmClearLog() {
        val count = allRecords.size
        AlertDialog.Builder(this)
            .setTitle("Clear bus log?")
            .setMessage("This removes all $count recorded events from this screen. It can't be undone.")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Clear") { _, _ ->
                bus.clearLog()
                // bus.log's own emission (empty list) drives allRecords/refresh via the collector above; the filter is cleared
                // here too so it does not survive pointing at topics that no longer exist.
                selectedTopics.clear()
            }
            .show()
    }

    // ── About ────────────────────────────────────────────────────────────────

    /** The screen file's explanation of the tab that is showing (a list has no card, so no info icon). */
    private fun showAbout() {
        val list = listOf("traffic", "map", "sockets", "rules").getOrNull(currentTab) ?: return
        AlertDialog.Builder(this)
            .setTitle(listOf("Traffic", "Map", "Sockets", "Rules")[currentTab])
            .setMessage(screen.list(list).help ?: "")
            .setPositiveButton("Close", null)
            .show()
    }

    // ── Row detail / copy ────────────────────────────────────────────────────

    /**
     * The sheet a tapped Traffic row opens (7.49.0): a packet's who, when, how long, route (every hop by its real file, and where it
     * stopped or was last seen), what was sent and the answer; a bus event's sender, receivers and payload. Copy puts everything the
     * log holds for the row on the clipboard.
     */
    private fun showDetail(record: BusRecord, receiverCount: Int?) {
        val sentAt = preciseTimeFormat.format(Date(record.timestampMs - (record.packet?.elapsedMillis ?: record.multicast?.elapsedMillis ?: 0L)))
        showParts(PacketSheet.parts(record, receiverCount, sentAt), record.payload)
    }

    /** One sheet from a list of parts, with Copy for [copyText] and, when given, one more button ([extra]: its label and what it does). */
    private fun showParts(parts: List<PacketSheet.Part>, copyText: String, extra: Pair<String, () -> Unit>? = null) {
        var sheet: FormSheet.Handle? = null
        sheet = FormSheet.show(this) {
            for (part in parts) {
                when (part) {
                    is PacketSheet.Part.Title -> title(part.text)
                    is PacketSheet.Part.Label -> label(part.text)
                    is PacketSheet.Part.Line -> line(part.label, part.value, part.tone)
                    is PacketSheet.Part.Note -> note(part.text, part.tone)
                    PacketSheet.Part.Rule -> hairline()
                }
            }
            extra?.let { (label, action) -> button(label) { sheet?.dismiss(); action() } }
            button("Copy") { copyToClipboard(copyText) }
        }
    }

    private fun copyToClipboard(payload: String) {
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("Event payload", payload))
        Toast.makeText(this, "Copied", Toast.LENGTH_SHORT).show()
    }

    // ── Filter sheet ─────────────────────────────────────────────────────────

    /**
     * The topic filter: a bottom sheet with a search field on top and a mark on each chosen topic (the same sheet the Exclude App v2
     * card opens). Every tap applies at once, so there is no Apply step.
     *
     * Topics offered come from [allRecords] (what the log currently holds, not an ever-growing history), so a topic that scrolled
     * out of the capacity-bounded log stops being offered, and "Clear log" empties the list too.
     *
     * No mark means "All": [selectedTopics] stays empty, the button shows no count and every event shows. Marking topics shows only
     * those; marking every topic shows everything too, and the count is hidden then as well, since nothing is left out. Two choices
     * come first (7.48.0): "Only problems" keeps what did not go through, and "Show packets inside one capability" brings back the
     * routine packets inside one capability, which are hidden by default ([TrafficFilter]).
     */
    private fun showVersionSheet() {
        OptionSheet.showMany(this, TrafficFilter.versionOptions, TrafficFilter.versionsMarked(selectedVersions)) { now ->
            selectedVersions.clear()
            selectedVersions.addAll(TrafficFilter.versionsOf(now))
            refresh()
        }
    }

    private fun showFilterSheet() {
        // Shown and searched by the same names as the titles; kept as the log's own.
        val known = allRecords.map { it.topicName }.distinct()
        val names = known.map(MessageName::of).distinct().sorted()
        val shown = TrafficFilter.Choice(selectedTopics.map(MessageName::of).toSet(), problemsOnly, showInside)
        OptionSheet.showManySearchable(this, TrafficFilter.options(names), TrafficFilter.marked(shown), hint = "Search topics") { now ->
            val chosen = TrafficFilter.choiceOf(now)
            selectedTopics.clear()
            selectedTopics.addAll(MessageName.topics(chosen.topics, known))
            problemsOnly = chosen.problemsOnly
            showInside = chosen.showInside
            refresh()
        }
    }

    /** What to sort by, a line, then which way. Applies at once, like the filter. */
    private fun showSortSheet() {
        OptionSheet.showTwoChoices(this, TrafficSort.byOptions, sort.by.option, TrafficSort.orderOptions, sort.order.option) { by, order ->
            sort = TrafficSort.choiceOf(by, order)
            refresh()
        }
    }

    // ── Rendering ────────────────────────────────────────────────────────────

    private fun refresh() {
        // The old bus's routes plus the packet network's: an endpoint is "received" by the service that serves it.
        val routes = bus.routes() + net.addresses().map { BusRoute("net:$it", listOf(it.substringBefore('.')), isRequest = true) }
        val sockets = SocketsView.rows(net.sockets())
        socketWarning = SocketsView.warning(sockets)
        showTraffic(routes)
        showMap()
        showSockets(sockets)
        showRules(routes)
    }

    /** A socket is not in this list, so the first row points to its tab when one has a problem ([socketWarning]). */
    private fun showTraffic(routes: List<BusRoute>) {
        val receivers = routes.associate { it.topicName to it.receivers.size }
        val visible = TrafficSort.sorted(TrafficFilter.visible(allRecords, choice()), sort)
        val summary = TrafficFilter.summary(allRecords.filter { selectedVersions.isEmpty() || TrafficFilter.versionOf(it) in selectedVersions }, System.currentTimeMillis())
        val summaryText = TrafficFilter.summaryText(summary, showInside)
        val rows = visible.map { record -> trafficRow(record, receivers[record.topicName]) }
        screen.list("traffic").rows(
            if (summaryText.isEmpty() && socketWarning.isEmpty()) rows else listOf(summaryRow(summary, summaryText)) + rows,
            if (allRecords.isEmpty()) "No events yet" else "Nothing matches the filter",
        )

        screen.action("versions").count = TrafficFilter.versionBadge(selectedVersions)
        screen.action("filter").count = TrafficFilter.badge(choice(), allRecords.map { it.topicName }.toHashSet())
    }

    /** The first row: how the last five minutes went, so one look says whether something needs attention. */
    private fun summaryRow(summary: TrafficFilter.Summary, text: String) = ListRow(
        key = SUMMARY_KEY,
        title = "● Last 5 minutes",
        tone = if (summary.problems > 0 || socketWarning.isNotEmpty()) RowTone.ATTENTION else RowTone.OK,
        subtitle = text.ifEmpty { "no packets" },
        note = listOfNotNull(
            "Open the filter and choose \"${TrafficFilter.PROBLEMS_ONLY}\" to see them".takeIf { summary.problems > 0 && !problemsOnly },
            socketWarning.ifEmpty { null },
        ).joinToString("\n"),
    )

    private fun trafficRow(record: BusRecord, receiverCount: Int?): ListRow {
        val text = TrafficRowText.of(record, receiverCount)
        return ListRow(
            key = record.id.toString(),
            title = text.title,
            trailing = timeFormat.format(Date(record.timestampMs)),
            subtitle = TrafficSort.metric(record, sort, text.metric),
            body = text.info,
            note = text.note,
            tone = text.tone,
            onClick = { showDetail(record, receiverCount) },
        )
    }

    /** The Map tab (7.50.0): the core and each capability's router as a row; a tap opens its sheet. */
    private fun showMap() {
        val model = NetworkMap.build(net.levels(), net.stats(), net::profileOf, bus.health(), SocketsView.boxes(net.sockets()))
        val rows = NetworkMap.rows(model).map { row ->
            ListRow(
                key = row.title, title = row.title, trailing = row.kind, subtitle = row.metric, body = row.info, note = row.note,
                tone = NetworkMap.toneOf(row.level),
                onClick = {
                    val router = model.routers.firstOrNull { it.service == row.service }
                    if (router == null) showParts(NetworkMap.coreSheet(model), NetworkMap.text(NetworkMap.coreSheet(model)))
                    else showParts(NetworkMap.routerSheet(router), NetworkMap.text(NetworkMap.routerSheet(router)), "Show its traffic" to { showTrafficOf(router.service) })
                },
            )
        }
        screen.list("map").rows(rows)
    }

    /** The Sockets tab (7.98.16): one row for each connection, those with a problem first. */
    private fun showSockets(sockets: List<SocketsView.Row>) = screen.list("sockets").rows(sockets.map { row ->
        ListRow(
            key = "${row.address} ${row.from}", title = row.title, trailing = row.state, subtitle = row.route, body = row.metric, note = row.note,
            tone = NetworkMap.toneOf(row.level), onClick = { showSocket(row.address) },
        )
    })

    /** A socket's sheet (7.98.0): who asks and what, with a button that keeps every question from now on, or stops that. */
    private fun showSocket(address: String) {
        val socket = net.sockets().firstOrNull { it.address == address } ?: return
        val parts = SocketsView.sheet(socket) { timeFormat.format(Date(it)) }
        showParts(parts, NetworkMap.text(parts), (if (socket.watched) "Stop watching" else "Watch every question") to { net.watch(address, !socket.watched); refresh() })
    }

    /** Switches to Traffic with only the packets this capability sent or received (and the routine ones inside it), as the filter would. */
    private fun showTrafficOf(service: String) {
        val topics = allRecords.filter { it.packet?.let { p -> p.fromService == service || p.toService == service } == true }.map { it.topicName }.toSet()
        if (topics.isEmpty()) {
            Toast.makeText(this, "No packets from or to $service yet", Toast.LENGTH_SHORT).show()
            return
        }
        selectedTopics.clear()
        selectedTopics.addAll(topics)
        problemsOnly = false
        showInside = true
        selectedVersions.clear()
        screen.tabs.select(0)
        refresh()
    }

    private fun showRules(routes: List<BusRoute>) {
        val seen = allRecords.groupBy { it.topicName }.mapValues { (_, records) -> records.map { it.publisherId } }
        val rows = RulesView.rows(bus.declared(), routes, seen).sortedBy { MessageName.of(it.topic) }.map { rule ->
            ListRow(
                key = rule.topic, title = "● ${MessageName.of(rule.topic)}", trailing = if (rule.isRequest) "request" else "",
                subtitle = rule.sender, body = rule.receiver, note = rule.note, expanded = true,
                tone = if (rule.note.isEmpty()) RowTone.OK else RowTone.ATTENTION,
            )
        }
        screen.list("rules").rows(rows)
    }

    private companion object {
        /** A burst of events is drawn once, this long after the last one. */
        const val REFRESH_DELAY_MS = 250L

        /** How often the counters of the sockets are looked at, and the place of their tab. */
        const val SOCKETS_LOOK_MS = 1_000L
        const val SOCKETS_TAB = 2

        /** The summary row's key; a packet's row is keyed by its record id, so the two never collide. */
        const val SUMMARY_KEY = "summary"
    }
}
