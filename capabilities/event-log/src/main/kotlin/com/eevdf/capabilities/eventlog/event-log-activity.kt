package com.eevdf.capabilities.eventlog

import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Bundle
import android.view.LayoutInflater
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.Toolbar
import androidx.core.widget.TextViewCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.eevdf.capabilities.designsystem.output.BadgeActionView
import com.eevdf.capabilities.designsystem.output.OptionSheet
import com.eevdf.capabilities.designsystem.output.ScreenChrome
import com.eevdf.capabilities.designsystem.output.ScreenColors
import com.eevdf.kernel.eventbus.BusEventRecord
import com.eevdf.kernel.eventbus.EventBus
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.inject.Inject

/**
 * Read-only diagnostic screen: every event published on the kernel bus,
 * newest first, live-updating, with a multi-topic filter, expandable
 * payloads, and a way to clear the in-memory log.
 *
 * Every row shows who published it (`BusEventRecord.publisherId`, mandatory
 * on every [EventBus.publish] call) alongside the topic and payload — the
 * whole point of that field being mandatory rather than optional is that
 * this screen never has a row with an unexplained source. A
 * [com.eevdf.kernel.eventbus.RequestTopic] round trip (via
 * [EventBus.request]/[EventBus.respondTo]) shows up as two rows under the
 * same topic name: one from the requester ("→ …") and one from the
 * responder ("← …").
 *
 * Reads [EventBus.log] — a plain diagnostic feed of every [EventBus.publish]
 * call, not a [com.eevdf.kernel.eventbus.Topic] subscription — see this
 * capability's manifest.kt for why that isn't a rule-3 exception.
 *
 * FUTURE (not yet implemented, intentionally out of scope):
 *  - Colour-coding rows by topic category (alarm / task / sync / …).
 */
@AndroidEntryPoint
class EventLogActivity : AppCompatActivity() {

    @Inject lateinit var bus: EventBus

    private lateinit var recyclerView: RecyclerView
    private lateinit var emptyView: TextView
    private lateinit var clearFilterView: TextView
    private var filterBadge: BadgeActionView? = null
    private lateinit var rootView: View
    private val adapter = EventLogAdapter(
        onRowClicked = { id -> toggleExpanded(id) },
        onCopyClicked = { payload -> copyToClipboard(payload) },
    )

    /** Latest snapshot from [EventBus.log] — the full, unfiltered history. */
    private var allRecords: List<BusEventRecord> = emptyList()

    /**
     * Empty means "All". Deliberately a distinct state rather than "every
     * known topic individually checked" — see [showFilterSheet] for how
     * the two get reconciled when they'd otherwise mean the same thing.
     */
    private val selectedTopics = mutableSetOf<String>()

    private val expandedIds = mutableSetOf<Long>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_event_log)

        val toolbar = findViewById<Toolbar>(R.id.toolbar)
        setSupportActionBar(toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        supportActionBar?.title = "Event Log"

        recyclerView    = findViewById(R.id.rvEventLog)
        emptyView       = findViewById(R.id.tvEventLogEmpty)
        clearFilterView = findViewById(R.id.tvEventLogClearFilter)
        rootView        = findViewById<ViewGroup>(android.R.id.content).getChildAt(0)
        recyclerView.layoutManager = LinearLayoutManager(this)
        recyclerView.adapter = adapter

        clearFilterView.setOnClickListener {
            selectedTopics.clear()
            refresh()
        }

        // repeatOnLifecycle so collection pauses/resumes with the Activity
        // instead of leaking a live collector while backgrounded.
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                bus.log.collect { records ->
                    allRecords = records
                    // A topic the filter is currently pinned to can fall out
                    // of the log entirely (buffer eviction, or Clear log) —
                    // pruning it here is what makes "fall back to All when
                    // nothing's left for this topic" actually happen, rather
                    // than leaving the user stuck on a permanently-empty
                    // filtered view with no obvious way out.
                    val known = records.map { it.topicName }.toHashSet()
                    selectedTopics.retainAll(known)
                    refresh()
                }
            }
        }
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.menu_event_log, menu)
        // The filter button is built in code: the filter icon with a count badge, in the look's bar colors.
        val badge = BadgeActionView(this).also { it.setOnClickListener { showFilterSheet() } }
        menu.findItem(R.id.action_filter).actionView = badge
        filterBadge = badge
        updateBadge()
        ScreenChrome.apply(rootView, findViewById(R.id.toolbar))
        return true
    }

    override fun onResume() {
        super.onResume()
        applyLook()
    }

    /** The page, toolbar and rows take the look's colors; runs each time the screen comes to the front, so a look picked in Settings shows on return. */
    private fun applyLook() {
        val colors = ScreenChrome.colors(this)
        ScreenChrome.apply(rootView, findViewById(R.id.toolbar))
        emptyView.setTextColor(colors.hint)
        clearFilterView.setTextColor(colors.accent)
        adapter.setColors(colors)
        invalidateOptionsMenu()
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean = when (item.itemId) {
        R.id.action_clear_log -> { confirmClearLog(); true }
        else -> super.onOptionsItemSelected(item)
    }

    override fun onSupportNavigateUp(): Boolean { finish(); return true }

    // ── Clear log ────────────────────────────────────────────────────────────

    private fun confirmClearLog() {
        val count = allRecords.size
        AlertDialog.Builder(this)
            .setTitle("Clear event log?")
            .setMessage("This removes all $count recorded events from this screen. It can't be undone.")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Clear") { _, _ ->
                bus.clearLog()
                // bus.log's own emission (empty list) drives allRecords/refresh
                // via the collector above; clearing the filter and expanded
                // set here too so neither survives pointing at ids that no
                // longer exist.
                selectedTopics.clear()
                expandedIds.clear()
            }
            .show()
    }

    // ── Row expand/collapse ──────────────────────────────────────────────────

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
     * The topic filter: a bottom sheet from the toolbar's filter icon, with a search field on top and a mark on each chosen topic
     * (the same sheet the Exclude App v2 card opens). Every tap applies at once, so there is no Apply step.
     *
     * Topics offered come from [allRecords] (what the log currently holds, not an ever-growing history), so a topic that scrolled out
     * of the capacity-bounded log stops being offered, and "Clear log" empties the list too.
     *
     * No mark means "All": [selectedTopics] stays empty, the badge is hidden and every event shows. Marking topics shows only those;
     * marking every topic shows everything too, and the badge is hidden then as well, since nothing is left out.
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
        val visible = if (selectedTopics.isEmpty()) {
            allRecords
        } else {
            allRecords.filter { it.topicName in selectedTopics }
        }
        adapter.submit(visible.map { EventLogRow(it, expanded = it.id in expandedIds) })

        updateBadge()

        val noneAtAll     = allRecords.isEmpty()
        val filteredEmpty = visible.isEmpty() && !noneAtAll
        emptyView.visibility = if (noneAtAll || filteredEmpty) View.VISIBLE else View.GONE
        emptyView.text = if (noneAtAll) "No events yet" else "No events for this topic"
        clearFilterView.visibility = if (filteredEmpty) View.VISIBLE else View.GONE
    }

    /** How many topics the filter leaves in: zero (badge hidden) when nothing is marked or every known topic is. */
    private fun updateBadge() {
        val known = allRecords.map { it.topicName }.toHashSet()
        val count = if (selectedTopics.isEmpty() || selectedTopics.containsAll(known)) 0 else selectedTopics.size
        filterBadge?.setCount(count)
    }
}

// ── Event list ───────────────────────────────────────────────────────────────

private data class EventLogRow(val record: BusEventRecord, val expanded: Boolean)

/** How much of the row's text color the touch ripple keeps. */
private const val RIPPLE_ALPHA = 0x22000000

private class EventLogAdapter(
    private val onRowClicked: (Long) -> Unit,
    private val onCopyClicked: (String) -> Unit,
) : RecyclerView.Adapter<EventLogAdapter.VH>() {

    private val timeFormat = SimpleDateFormat("HH:mm:ss", Locale.getDefault())
    private var rows: List<EventLogRow> = emptyList()
    private var colors: ScreenColors? = null

    /** The look's colors for the rows; the rows are redrawn with them. */
    fun setColors(c: ScreenColors) {
        colors = c
        notifyDataSetChanged()
    }

    fun submit(newRows: List<EventLogRow>) {
        val diff = DiffUtil.calculateDiff(RowDiff(rows, newRows))
        rows = newRows
        diff.dispatchUpdatesTo(this)
    }

    override fun getItemCount() = rows.size
    override fun getItemId(position: Int) = rows[position].record.id

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
        VH(LayoutInflater.from(parent.context).inflate(R.layout.item_event_log_entry, parent, false))

    override fun onBindViewHolder(holder: VH, position: Int) {
        val row = rows[position]
        holder.topic.text        = row.record.topicName
        holder.timestamp.text    = timeFormat.format(Date(row.record.timestampMs))
        holder.publisher.text    = "by ${row.record.publisherId}"
        holder.payload.text      = row.record.payload.ifBlank { "(no payload)" }
        holder.payload.maxLines  = if (row.expanded) Int.MAX_VALUE else 2
        holder.copyRow.visibility = if (row.expanded) View.VISIBLE else View.GONE
        holder.itemView.setOnClickListener { onRowClicked(row.record.id) }
        holder.copyText.setOnClickListener { onCopyClicked(row.record.payload) }
        colors?.let { c ->
            // The row keeps its touch ripple; only the surface under it and the text colors follow the look.
            val ripple = ColorStateList.valueOf((c.body and 0x00FFFFFF) or RIPPLE_ALPHA)
            holder.itemView.background = RippleDrawable(ripple, ColorDrawable(c.row), null)
            holder.topic.setTextColor(c.title)
            holder.timestamp.setTextColor(c.hint)
            holder.publisher.setTextColor(c.hint)
            holder.payload.setTextColor(c.body)
            holder.copyText.setTextColor(c.accent)
            TextViewCompat.setCompoundDrawableTintList(holder.copyText, ColorStateList.valueOf(c.accent))
            holder.divider.setBackgroundColor(c.divider)
        }
    }

    init { setHasStableIds(true) }

    class VH(v: View) : RecyclerView.ViewHolder(v) {
        val topic:     TextView = v.findViewById(R.id.tvEventLogTopic)
        val timestamp: TextView = v.findViewById(R.id.tvEventLogTimestamp)
        val publisher: TextView = v.findViewById(R.id.tvEventLogPublisher)
        val payload:   TextView = v.findViewById(R.id.tvEventLogPayload)
        val copyRow:   View     = v.findViewById(R.id.rowEventLogCopy)
        val copyText:  TextView = v.findViewById(R.id.tvEventLogCopy)
        val divider:   View     = v.findViewById(R.id.viewEventLogDivider)
    }

    private class RowDiff(
        private val old: List<EventLogRow>,
        private val new: List<EventLogRow>,
    ) : DiffUtil.Callback() {
        override fun getOldListSize() = old.size
        override fun getNewListSize() = new.size
        override fun areItemsTheSame(oldPos: Int, newPos: Int) =
            old[oldPos].record.id == new[newPos].record.id
        override fun areContentsTheSame(oldPos: Int, newPos: Int) =
            old[oldPos] == new[newPos]
    }
}
