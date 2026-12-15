package com.eevdf.capabilities.eventlog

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
import com.eevdf.kernel.eventbus.BusEventRecord
import com.eevdf.kernel.eventbus.BusRoute
import com.eevdf.kernel.eventbus.EventBus
import com.eevdf.kernel.network.CoreRouter
import com.eevdf.kernel.supervisor.CapabilityHealth
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.inject.Inject

/**
 * Read-only diagnostic screen over the kernel bus, with three tabs of rows. The page is `assets/screens/event-log.screen.yaml`; this
 * class binds its three lists and the toolbar (the filter button with its count, Clear log and About in the overflow menu) and builds
 * no view.
 *
 *  - **Traffic** — every event and every packet, newest first, live, three lines each ([TrafficRowText], 7.47.0): the title and time;
 *    the metric (a packet: how it ended, how long it took, who sent it to whom; a bus event: the sender and its receivers); and what
 *    was sent. An orange line says where a packet stopped and why. Tap a row for its sheet ([PacketSheet]): the route, what was sent
 *    and the answer, with Copy.
 *  - **Map** — every capability the bus has seen: topics it has sent (counted from the log), topics it receives, and whether the
 *    supervisor still lets the bus deliver to it.
 *  - **Rules** — every topic with the senders and receivers its capabilities' manifests declare (asks and answers for a request),
 *    and a note on each topic whose manifests, live receivers or seen senders disagree. Read only: set at development.
 *
 * Reads [EventBus.log], [EventBus.routes] and [EventBus.health]: the bus's own diagnostic views, not a
 * [com.eevdf.kernel.eventbus.Topic] subscription — see this capability's manifest.kt for why that isn't a rule-3 exception.
 */
@AndroidEntryPoint
class EventLogActivity : ScreenActivity() {

    @Inject lateinit var bus: EventBus
    @Inject lateinit var net: CoreRouter

    override val screenName = "event-log"

    private lateinit var screen: ScreenHandle

    /** Latest snapshot from [EventBus.log] — the full, unfiltered history. */
    private var allRecords: List<BusEventRecord> = emptyList()

    /**
     * Empty means "All". Deliberately a distinct state rather than "every known topic individually checked" — see
     * [showFilterSheet] for how the two get reconciled when they'd otherwise mean the same thing.
     */
    private val selectedTopics = mutableSetOf<String>()

    /** The two other choices of the filter sheet (7.48.0): only what did not go through; and the routine packets inside one capability. */
    private var problemsOnly = false
    private var showInside = false

    private fun choice() = TrafficFilter.Choice(selectedTopics.toSet(), problemsOnly, showInside)

    private var currentTab = 0
    private val timeFormat = SimpleDateFormat("HH:mm:ss", Locale.getDefault())
    private val preciseTimeFormat = SimpleDateFormat("HH:mm:ss.SSS", Locale.getDefault())

    override fun onScreen(screen: ScreenHandle) {
        this.screen = screen
        screen.action("filter").onClick { showFilterSheet() }
        screen.menuItem("clear").onClick { confirmClearLog() }
        screen.menuItem("about").onClick { showAbout() }
        screen.tabs.onSelect { currentTab = it }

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

    // ── Clear log ────────────────────────────────────────────────────────────

    private fun confirmClearLog() {
        val count = allRecords.size
        AlertDialog.Builder(this)
            .setTitle("Clear event log?")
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
        val list = listOf("traffic", "map", "rules").getOrNull(currentTab) ?: return
        AlertDialog.Builder(this)
            .setTitle(listOf("Traffic", "Map", "Rules")[currentTab])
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
    private fun showDetail(record: BusEventRecord, receiverCount: Int?) {
        val sentAt = preciseTimeFormat.format(Date(record.timestampMs - (record.packet?.elapsedMillis ?: 0L)))
        val parts = PacketSheet.parts(record, receiverCount, sentAt)
        FormSheet.show(this) {
            for (part in parts) {
                when (part) {
                    is PacketSheet.Part.Title -> title(part.text)
                    is PacketSheet.Part.Label -> label(part.text)
                    is PacketSheet.Part.Line -> line(part.label, part.value)
                    is PacketSheet.Part.Note -> note(part.text)
                    PacketSheet.Part.Rule -> hairline()
                }
            }
            button("Copy") { copyToClipboard(record.payload) }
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
    private fun showFilterSheet() {
        val known = allRecords.map { it.topicName }.distinct().sorted()
        OptionSheet.showManySearchable(this, TrafficFilter.options(known), TrafficFilter.marked(choice()), hint = "Search topics") { now ->
            val chosen = TrafficFilter.choiceOf(now)
            selectedTopics.clear()
            selectedTopics.addAll(chosen.topics)
            problemsOnly = chosen.problemsOnly
            showInside = chosen.showInside
            refresh()
        }
    }

    // ── Rendering ────────────────────────────────────────────────────────────

    private fun refresh() {
        // The old bus's routes plus the packet network's: an endpoint is "received" by the service that serves it.
        val routes = bus.routes() + net.addresses().map { BusRoute("net:$it", listOf(it.substringBefore('/')), isRequest = true) }
        showTraffic(routes)
        showMap(routes)
        showRules(routes)
    }

    private fun showTraffic(routes: List<BusRoute>) {
        val receivers = routes.associate { it.topicName to it.receivers.size }
        val visible = TrafficFilter.visible(allRecords, choice())
        val summary = TrafficFilter.summary(allRecords, System.currentTimeMillis())
        val summaryText = TrafficFilter.summaryText(summary, showInside)
        val rows = visible.map { record -> trafficRow(record, receivers[record.topicName]) }
        screen.list("traffic").rows(
            if (summaryText.isEmpty()) rows else listOf(summaryRow(summary, summaryText)) + rows,
            if (allRecords.isEmpty()) "No events yet" else "Nothing matches the filter",
        )

        screen.action("filter").count = TrafficFilter.badge(choice(), allRecords.map { it.topicName }.toHashSet())
    }

    /** The first row: how the last five minutes went, so one look says whether something needs attention. */
    private fun summaryRow(summary: TrafficFilter.Summary, text: String) = ListRow(
        key = SUMMARY_KEY,
        title = "Last 5 minutes",
        subtitle = text,
        note = if (summary.problems > 0 && !problemsOnly) "Open the filter and choose \"${TrafficFilter.PROBLEMS_ONLY}\" to see them" else "",
    )

    private fun trafficRow(record: BusEventRecord, receiverCount: Int?): ListRow {
        val text = TrafficRowText.of(record, receiverCount)
        return ListRow(
            key = record.id.toString(),
            title = text.title,
            trailing = timeFormat.format(Date(record.timestampMs)),
            subtitle = text.metric,
            body = text.info,
            note = text.note,
            onClick = { showDetail(record, receiverCount) },
        )
    }

    private fun showMap(routes: List<BusRoute>) {
        val health = bus.health()
        val sent = allRecords.groupBy { it.publisherId }.mapValues { (_, records) -> records.map { it.topicName }.distinct().size }
        val received = HashMap<String, MutableSet<String>>()
        for (route in routes) for (id in route.receivers) received.getOrPut(id) { mutableSetOf() }.add(route.topicName)

        val ids = (sent.keys + received.keys + health.keys).toSortedSet()
        val rows = ids.map { id ->
            val state = if (health[id]?.health == CapabilityHealth.UNAVAILABLE) "quarantined" else "available"
            ListRow(
                key = id, title = id, trailing = state, expanded = true,
                body = "sends ${topics(sent[id] ?: 0)} · receives ${topics(received[id]?.size ?: 0)}",
            )
        }
        screen.list("map").rows(rows)
    }

    private fun showRules(routes: List<BusRoute>) {
        val seen = allRecords.groupBy { it.topicName }.mapValues { (_, records) -> records.map { it.publisherId } }
        val rows = RulesView.rows(bus.declared(), routes, seen).map { rule ->
            ListRow(
                key = rule.topic, title = rule.topic, trailing = if (rule.isRequest) "request" else "",
                subtitle = rule.sender, body = rule.receiver, note = rule.note, expanded = true,
            )
        }
        screen.list("rules").rows(rows)
    }

    private fun topics(n: Int) = if (n == 1) "1 topic" else "$n topics"

    private companion object {
        /** A burst of events is drawn once, this long after the last one. */
        const val REFRESH_DELAY_MS = 250L

        /** The summary row's key; a packet's row is keyed by its record id, so the two never collide. */
        const val SUMMARY_KEY = "summary"
    }
}
