package com.eevdf.capabilities.grouppicker.output

import android.app.Dialog
import android.os.Bundle
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.DialogFragment
import com.eevdf.capabilities.designsystem.output.ListSheet
import com.eevdf.capabilities.designsystem.output.SheetItem
import com.eevdf.capabilities.grouppicker.state.RecentGroupPrefs
import com.eevdf.capabilities.taskstorage.PickerDrill
import com.eevdf.capabilities.taskstorage.Task
import com.google.android.material.bottomsheet.BottomSheetDialog

/**
 * A bottom sheet (a DialogFragment over a [BottomSheetDialog], drawn by the design system's [ListSheet]) that replaces the plain [Spinner]
 * for Parent Group selection.  Sections (top → bottom):
 *
 *   ┌─────────────────────────────┐
 *   │  [←]  Select Parent Group   │  title row; ← only while drilling into a repeated name
 *   ├─────────────────────────────┤
 *   │  🔍  Search…               │  pattern-match field (same logic as category)
 *   ├─────────────────────────────┤
 *   │  Recent                     │  header — hidden when no recent history
 *   │  ○ Group Alpha              │  up to 8 most-recently chosen groups
 *   │  ─────────────────────────  │
 *   │  All Groups                 │  header
 *   │  ○ None (root level)        │
 *   │  ○ Group Alpha              │  full sorted list, filtered by search
 *   │  …                          │
 *   ├─────────────────────────────┤
 *   │  [ Close ]                  │  the only way out besides picking a row (and Back)
 *   └─────────────────────────────┘
 *
 * Caller wires [onGroupSelected] before showing; receives the chosen [Task]
 * (null = "None / root level").
 *
 * Generalized for the Links feature (symlinks/hardlinks): [title] and
 * [showNoneOption] let the same dialog serve as either the original
 * groups-only parent picker, or a picker over EVERY task/group (a link's
 * target can be any task, not just a group). [allGroups] intentionally keeps
 * its original name for source compatibility with [GroupSection]'s existing
 * call site — despite the name, callers may now pass any mixed task/group list.
 */
class PickerDialog : DialogFragment() {

    // ── Public API ────────────────────────────────────────────────────────────

    /** Full sorted list of selectable items (excluding the task being edited). */
    var allGroups: List<Task> = emptyList()

    /**
     * Every task and group the caller knows about — used only to find the ANCESTORS of the items in [allGroups]
     * when several of them share a name (the drill-down, see [PickerDrill]). Empty = [allGroups] alone, which is
     * enough when the ancestors are in it too.
     */
    var pathContext: List<Task> = emptyList()

    /** Currently selected item id (null = root / none). Used to pre-tick the item. */
    var currentGroupId: String? = null

    /** Dialog title. Defaults to the original parent-group picker's title. */
    var title: String = "Select Parent Group"

    /** Whether a "None" entry is offered (root-level / no target). */
    var showNoneOption: Boolean = true

    /** Label for the "None" entry when [showNoneOption] is true. */
    var noneLabel: String = "None (root level)"

    /** Invoked on the main thread when the user taps an item. */
    var onGroupSelected: ((Task?) -> Unit)? = null

    // ── Views ─────────────────────────────────────────────────────────────────

    private lateinit var sheet: ListSheet

    // ── Drill-down state ──────────────────────────────────────────────────────

    /** One screen of the drill-down: the name being narrowed ("process1") and the rows under it. */
    private data class DrillStep(val title: String, val rows: List<PickerDrill.Row>, val depth: Int)

    /** Empty = the normal list. Each pick of a repeated name pushes one step; Back pops one. */
    private val drillStack = ArrayDeque<DrillStep>()

    /** Everything needed to walk up from a candidate to its ancestors. */
    private val byId: Map<String, Task> by lazy { (pathContext + allGroups).associateBy { it.id } }

    // ── Lifecycle ─────────────────────────────────────────────────────────────

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog = BottomSheetDialog(requireContext())

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?
    ): View {
        sheet = ListSheet.build(
            requireContext(), requireDialog() as BottomSheetDialog, hint = "Search groups",
            onQuery = { applyFilter(it) },
            onBack = { goBack() },
        )
        return sheet.content
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        sheet.setTitle(title)
        // The system Back key goes up one drill step before it closes the sheet.
        dialog?.setOnKeyListener { _, keyCode, event ->
            if (keyCode == KeyEvent.KEYCODE_BACK && event.action == KeyEvent.ACTION_UP && drillStack.isNotEmpty()) {
                goBack(); true
            } else false
        }
        // Initial render
        applyFilter("")
    }

    override fun onStart() {
        super.onStart()
        // The search takes the keyboard at once, as the full-screen picker did.
        sheet.prepare(requireDialog() as BottomSheetDialog, keyboardOnOpen = true)
    }

    // ── Choosing and drilling down ────────────────────────────────────────────

    /** The final choice: remembered as Recent, handed to the caller, and the dialog closes. */
    private fun finish(chosen: Task?) {
        RecentGroupPrefs.push(requireContext(), chosen?.id)
        onGroupSelected?.invoke(chosen)
        dismiss()
    }

    /** A distinct-name row (or a drill row) was tapped: choose its task if it is unique, else show where they are. */
    private fun onRowPicked(row: PickerDrill.Row) {
        val depth = drillStack.lastOrNull()?.depth ?: 0
        when (val next = PickerDrill.next(row.candidates, byId, depth)) {
            is PickerDrill.Next.Chosen -> finish(next.task)
            is PickerDrill.Next.Ask    -> {
                drillStack.addLast(DrillStep(next.title, next.rows, next.depth))
                renderDrill()
            }
        }
    }

    /** One step up: the previous drill list, or the normal list again. */
    private fun goBack() {
        if (drillStack.isEmpty()) return
        drillStack.removeLast()
        showLevel()
    }

    private fun renderDrill() = showLevel()

    /**
     * Shows the current level — the normal list, or the drill step on top of the stack — with the SAME structure
     * either way: title bar (with ← while drilling), search bar, Recent, All Groups. The search box starts empty at
     * every level and filters that level's rows only.
     */
    private fun showLevel() {
        val step = drillStack.lastOrNull()
        sheet.setTitle(step?.title ?: title)
        sheet.setBackVisible(step != null)
        sheet.clearQuery()
        applyFilter("")
    }

    // ── Filter ────────────────────────────────────────────────────────────────

    /**
     * Rebuilds the adapter item list for the given [query].
     *
     * • Empty query   → show Recent section (if any) + full All Groups list.
     * • Non-empty     → hide Recent, show only filtered All Groups list.
     *
     * Filtering uses [String.contains] (case-insensitive) — the same "pattern
     * match" strategy used for the category autocomplete adapter filter.
     */
    private fun applyFilter(query: String) {
        val q = query.trim()
        val items = mutableListOf<PickerItem>()
        val step = drillStack.lastOrNull()

        if (step != null) {
            // A drill level: same sections as the normal list. "Recent" is per level — each recently chosen item that
            // is one of this level's candidates shows as the row that stands for it here (a recent item inside
            // pgroup1 shows as pgroup1), most recent first. "All Groups" is every row of the level.
            if (q.isEmpty()) {
                val recentIds  = RecentGroupPrefs.getIds(requireContext())
                val recentRows = recentIds.mapNotNull { id -> step.rows.firstOrNull { r -> r.candidates.any { it.id == id } } }.distinct()
                if (recentRows.isNotEmpty()) {
                    items += PickerItem.Header("Recent")
                    recentRows.forEach { items += PickerItem.Names(it) }
                    items += PickerItem.Divider
                }
                items += PickerItem.Header("All Groups")
                step.rows.forEach { items += PickerItem.Names(it) }
            } else {
                step.rows.filter { it.label.contains(q, ignoreCase = true) }.forEach { items += PickerItem.Names(it) }
            }
        } else if (q.isEmpty()) {
            // Recent section
            // Recent items are the EXACT item chosen, so one is picked directly (no drill-down); a repeated
            // name is labelled with its path so two of them can be told apart.
            val recentIds = RecentGroupPrefs.getIds(requireContext())
            val recentGroups = recentIds.mapNotNull { id -> allGroups.find { it.id == id } }
            if (recentGroups.isNotEmpty()) {
                items += PickerItem.Header("Recent")
                recentGroups.forEach { items += PickerItem.Entry(it, PickerDrill.label(it, allGroups, byId)) }
                items += PickerItem.Divider
            }

            // All groups section — one row per DISTINCT name; a name several share drills down when picked
            items += PickerItem.Header("All Groups")
            if (showNoneOption) items += PickerItem.Entry(null)
            PickerDrill.nameRows(allGroups).forEach { items += PickerItem.Names(it) }
        } else {
            // Filtered — no section headers, just matching names
            if (showNoneOption) items += PickerItem.Entry(null)
            PickerDrill.nameRows(allGroups)
                .filter { it.label.contains(q, ignoreCase = true) }
                .forEach { items += PickerItem.Names(it) }
        }

        sheet.setItems(items.map { toSheet(it) })
    }

    /** One picker item as a sheet line: the radio mark is on the row that holds the current choice. */
    private fun toSheet(item: PickerItem): SheetItem = when (item) {
        is PickerItem.Header  -> SheetItem.Header(item.label)
        is PickerItem.Divider -> SheetItem.Divider
        is PickerItem.Entry   -> SheetItem.Row(item.label ?: item.group?.name ?: noneLabel, item.group?.id == currentGroupId) { finish(item.group) }
        is PickerItem.Names   -> SheetItem.Row(item.row.label, item.row.candidates.any { it.id == currentGroupId }) { onRowPicked(item.row) }
    }

    // ── Data model ────────────────────────────────────────────────────────────

    sealed class PickerItem {
        data class Header(val label: String) : PickerItem()
        data class Entry(val group: Task?, val label: String? = null) : PickerItem()   // null = root; label overrides the name
        /** A row standing for every task in [row] that shares its label (see [PickerDrill]). */
        data class Names(val row: PickerDrill.Row) : PickerItem()
        object Divider                       : PickerItem()
    }
}
