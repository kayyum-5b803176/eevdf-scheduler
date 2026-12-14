package com.eevdf.capabilities.eventlog

import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.eevdf.capabilities.designsystem.output.OptionSheet
import com.eevdf.capabilities.designsystem.screens.PanelRow
import com.eevdf.capabilities.designsystem.screens.ScreenActivity
import com.eevdf.capabilities.designsystem.screens.ScreenHandle
import com.eevdf.kernel.eventbus.BusEventRecord
import com.eevdf.kernel.eventbus.BusRoute
import com.eevdf.kernel.eventbus.EventBus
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
 * Read-only diagnostic screen over the kernel bus, with three tabs. The page is `assets/screens/event-log.screen.yaml`; this class
 * binds its three panels and two buttons and builds no view.
 *
 *  - **Traffic** — every event published, newest first, live: topic, time, who sent it, how many receivers it had, the payload
 *    (tap a row for all of it, hold a row to copy it). The topic filter and Clear log are the two buttons of the bar.
 *  - **Map** — every capability the bus has seen: topics it has sent (counted from the log), topics it receives, and whether the
 *    supervisor still lets the bus deliver to it.
 *  - **Rules** — every topic with who has sent it and who receives it now. Read only: the routing is set at start-up.
 *
 * Reads [EventBus.log], [EventBus.routes] and [EventBus.health]: the bus's own diagnostic views, not a
 * [com.eevdf.kernel.eventbus.Topic] subscription — see this capability's manifest.kt for why that isn't a rule-3 exception.
 */
@AndroidEntryPoint
class EventLogActivity : ScreenActivity() {

    @Inject lateinit var bus: EventBus

    override val screenName = "event-log"

    private lateinit var screen: ScreenHandle

    /** Latest snapshot from [EventBus.log] — the full, unfiltered history. */
    private var allRecords: List<BusEventRecord> = emptyList()

    /**
     * Empty means "All". Deliberately a distinct state rather than "every known topic individually checked" — see
     * [showFilterSheet] for how the two get reconciled when they'd otherwise mean the same thing.
     */
    private val selectedTopics = mutableSetOf<String>()

    private val expandedIds = mutableSetOf<Long>()
    private val timeFormat = SimpleDateFormat("HH:mm:ss", Locale.getDefault())

    override fun onScreen(screen: ScreenHandle) {
        this.screen = screen
        screen.button("filter").onClick { showFilterSheet() }
        screen.button("clear").onClick { confirmClearLog() }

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
                // bus.log's own emission (empty list) drives allRecords/refresh via the collector above; the filter and the expanded
                // set are cleared here too so neither survives pointing at ids that no longer exist.
                selectedTopics.clear()
                expandedIds.clear()
            }
            .show()
    }

    // ── Row expand / copy ────────────────────────────────────────────────────

    private fun toggleExpanded(id: Long) {
        if (!expandedIds.add(id)) expandedIds.remove(id)
        refresh()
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
     * those; marking every topic shows everything too, and the count is hidden then as well, since nothing is left out.
     */
    private fun showFilterSheet() {
        val known = allRecords.map { it.topicName }.distinct().sorted()
        OptionSheet.showManySearchable(this, known, selectedTopics.toSet(), hint = "Search topics") { now ->
            selectedTopics.clear()
            selectedTopics.addAll(now)
            refresh()
        }
    }

    // ── Rendering ────────────────────────────────────────────────────────────

    private fun refresh() {
        val routes = bus.routes()
        showTraffic(routes)
        showMap(routes)
        showRules(routes)
    }

    private fun showTraffic(routes: List<BusRoute>) {
        val receivers = routes.associate { it.topicName to it.receivers.size }
        val visible = if (selectedTopics.isEmpty()) allRecords else allRecords.filter { it.topicName in selectedTopics }
        val rows = visible.take(MAX_TRAFFIC_ROWS).map { record -> trafficRow(record, receivers[record.topicName]) }.toMutableList()
        if (visible.size > MAX_TRAFFIC_ROWS) {
            rows += PanelRow("Older events not shown", "Showing the newest $MAX_TRAFFIC_ROWS of ${visible.size}. Use Filter to narrow the list.")
        }
        screen.panel("traffic").rows(rows, if (allRecords.isEmpty()) "No events yet" else "No events for this topic")

        val known = allRecords.map { it.topicName }.toHashSet()
        val count = if (selectedTopics.isEmpty() || selectedTopics.containsAll(known)) 0 else selectedTopics.size
        screen.button("filter").label = if (count == 0) "Filter" else "Filter ($count)"
    }

    private fun trafficRow(record: BusEventRecord, receiverCount: Int?): PanelRow {
        val expanded = record.id in expandedIds
        val payload = record.payload.ifBlank { "(no payload)" }
        val to = receiverCount?.let { " → $it receiver" + if (it == 1) "" else "s" }.orEmpty()
        val head = "${timeFormat.format(Date(record.timestampMs))} · by ${record.publisherId}$to"
        return PanelRow(
            title = record.topicName,
            subtitle = head + "\n" + if (expanded) payload else collapsed(payload),
            onClick = { toggleExpanded(record.id) },
            onLongClick = { copyToClipboard(record.payload) },
        )
    }

    /** The first two lines of a payload, cut at [COLLAPSED_CHARS], with an ellipsis when something was left out. */
    private fun collapsed(payload: String): String {
        val lines = payload.lines()
        if (lines.size <= COLLAPSED_LINES && payload.length <= COLLAPSED_CHARS) return payload
        return lines.take(COLLAPSED_LINES).joinToString("\n").take(COLLAPSED_CHARS) + "…"
    }

    private fun showMap(routes: List<BusRoute>) {
        val health = bus.health()
        val sent = allRecords.groupBy { it.publisherId }.mapValues { (_, records) -> records.map { it.topicName }.distinct().size }
        val received = HashMap<String, MutableSet<String>>()
        for (route in routes) for (id in route.receivers) received.getOrPut(id) { mutableSetOf() }.add(route.topicName)

        val ids = (sent.keys + received.keys + health.keys).toSortedSet()
        val rows = ids.map { id ->
            val state = if (health[id]?.health == CapabilityHealth.UNAVAILABLE) "quarantined" else "available"
            PanelRow(id, "sends ${topics(sent[id] ?: 0)} · receives ${topics(received[id]?.size ?: 0)} · $state")
        }
        screen.panel("map").rows(rows, "No capability has used the bus yet")
    }

    private fun showRules(routes: List<BusRoute>) {
        val senders = allRecords.groupBy { it.topicName }.mapValues { (_, records) -> records.map { it.publisherId }.distinct().sorted() }
        val byTopic = routes.associateBy { it.topicName }
        val rows = (byTopic.keys + senders.keys).toSortedSet().map { topic ->
            val route = byTopic[topic]
            val from = senders[topic].orEmpty().joinToString().ifEmpty { "none seen yet" }
            val to = route?.receivers.orEmpty().joinToString().ifEmpty { "nobody" }
            PanelRow(topic, "sends: $from\n" + if (route?.isRequest == true) "answered by: $to" else "receives: $to")
        }
        screen.panel("rules").rows(rows, "No topics yet")
    }

    private fun topics(n: Int) = if (n == 1) "1 topic" else "$n topics"

    private companion object {
        /** A burst of events is drawn once, this long after the last one. */
        const val REFRESH_DELAY_MS = 250L

        /** The log holds 500; drawing every row as a view each time is too heavy, so the newest are drawn and the rest are counted. */
        const val MAX_TRAFFIC_ROWS = 200
        const val COLLAPSED_LINES = 2
        const val COLLAPSED_CHARS = 160
    }
}
