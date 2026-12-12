package com.eevdf.capabilities.designsystem.screens

import android.content.Context
import android.view.View
import android.widget.FrameLayout
import androidx.appcompat.app.AlertDialog
import com.eevdf.capabilities.designsystem.entities.SkeletonIcon
import com.eevdf.capabilities.designsystem.entities.SkeletonSmallInput
import com.eevdf.capabilities.designsystem.output.DropdownCardView
import com.eevdf.capabilities.designsystem.output.NavCardView
import com.eevdf.capabilities.designsystem.output.OptionDialog
import com.eevdf.capabilities.designsystem.output.OptionSheet
import com.eevdf.capabilities.designsystem.output.SkeletonCardView
import com.eevdf.capabilities.designsystem.output.ValueCardView

/**
 * What an activity gets to touch on a screen it did not draw: one handle per item that has an `id` in the screen file.
 * A handle only reads and writes the item's DATA (its state, its text, what happens on a tap) — it has no way to change
 * how the item looks, so code cannot make one screen differ from the rest.
 */
class ScreenHandle internal constructor() {
    internal val toggles = HashMap<String, ToggleHandle>()
    internal val dropdowns = HashMap<String, DropdownHandle>()
    internal val choices = HashMap<String, ChoiceHandle>()
    internal val values = HashMap<String, ValueHandle>()
    internal val navs = HashMap<String, NavHandle>()
    internal val multichoices = HashMap<String, MultiChoiceHandle>()
    internal val statuses = HashMap<String, StatusHandle>()
    internal val slots = HashMap<String, SlotHandle>()
    internal val conditional = ArrayList<Triple<View, String, Boolean>>()   // view, toggle id, shown while ON

    fun toggle(id: String): ToggleHandle = toggles[id] ?: missing("toggle", id)
    fun dropdown(id: String): DropdownHandle = dropdowns[id] ?: missing("dropdown", id)
    fun choice(id: String): ChoiceHandle = choices[id] ?: missing("choice", id)
    fun value(id: String): ValueHandle = values[id] ?: missing("value", id)
    fun nav(id: String): NavHandle = navs[id] ?: missing("nav", id)
    fun multichoice(id: String): MultiChoiceHandle = multichoices[id] ?: missing("multichoice", id)
    fun status(id: String): StatusHandle = statuses[id] ?: missing("status", id)
    fun slot(id: String): SlotHandle = slots[id] ?: missing("custom", id)

    private fun missing(kind: String, id: String): Nothing =
        throw IllegalArgumentException("this screen has no $kind with id '$id' (check the screen file)")

    /** Shows or hides every item that has a `showIf`, from the current state of its toggle. */
    internal fun refreshVisibility() {
        for ((view, toggleId, shownWhenOn) in conditional) {
            val on = toggles[toggleId]?.checked ?: false
            view.visibility = if (on == shownWhenOn) View.VISIBLE else View.GONE
        }
    }
}

/** An on/off item. */
class ToggleHandle internal constructor(private val card: SkeletonCardView, private val screen: ScreenHandle) {
    var checked: Boolean = false
        set(value) { field = value; show() }
    private var listener: ((Boolean) -> Unit)? = null

    /** Shows [get]'s value now and calls [set] each time the user flips it. */
    fun bind(get: () -> Boolean, set: (Boolean) -> Unit) {
        listener = set
        checked = get()
        screen.refreshVisibility()
    }

    /** Called after the user flips it (not when code sets [checked]). */
    fun onChange(l: (Boolean) -> Unit) { listener = l }

    private fun show() {
        card.metric = if (checked) "enabled" else "disabled"
        // Rebuilt with the new state each time, so the switch and the state line cannot disagree.
        card.smallInputs = listOf(SkeletonSmallInput.Toggle(checked = checked, onChange = { now ->
            checked = now
            listener?.invoke(now)
            screen.refreshVisibility()
        }))
    }

    internal fun initialise() = show()
}

/** A pick-one item. */
class DropdownHandle internal constructor(private val card: DropdownCardView) {
    var selected: String?
        get() = card.selectedOption
        set(value) { card.selectedOption = value }
    var options: List<String>
        get() = card.options
        set(value) { card.options = value }

    /** Shows [get]'s value now and calls [set] each time the user picks. */
    fun bind(get: () -> String?, set: (String) -> Unit) {
        card.selectedOption = get()
        card.onOptionSelected = set
    }
}

/**
 * A pick-one item, drawn as a skeleton card: row 1 the title (and the info icon), row 2 the current value, row 3 a
 * hamburger. The hamburger (or a tap anywhere on the card) opens the options as a radio mark and a name each, in the
 * form [STYLE] names: a full-screen page with a close button ([OptionDialog]) or a bottom sheet ([OptionSheet]).
 * Picking one saves it and closes it.
 *
 * TEST MODE: [STYLE] = [OptionStyle.CLASSIC] brings back the 7.0.2 behaviour (value in the subtitle, a bare radio dialog).
 */
class ChoiceHandle internal constructor(
    private val card: SkeletonCardView,
    options: List<String>,
    private val context: Context,
    private val title: String,
) {
    /** The options, in the order shown. Starts as the screen file's list; code may replace it (for example per instance). */
    var options: List<String> = options

    /**
     * Asked each time the sheet opens: options that cannot be picked right now, each with the reason shown in brackets
     * after its name (option → reason). Default: none.
     */
    var disabled: () -> Map<String, String> = { emptyMap() }

    var selected: String? = null
        set(value) { field = value; show() }
    private var listener: ((String) -> Unit)? = null

    /** Shows [get]'s value now and calls [set] each time the user picks an option. */
    fun bind(get: () -> String?, set: (String) -> Unit) {
        listener = set
        selected = get()
    }

    private fun show() {
        if (STYLE != OptionStyle.CLASSIC) card.metric = selected else card.subtitle = selected   // row 2
        // Row 3 of the card: the hamburger. The whole card does the same.
        card.smallInputs = listOf(SkeletonSmallInput.IconButton(SkeletonIcon.HAMBURGER) { open() })
    }

    internal fun initialise() {
        show()
        card.setOnClickListener { open() }
    }

    private fun open() {
        val pick: (String) -> Unit = { picked ->
            selected = picked
            listener?.invoke(picked)
            Unit   // a lambda's last expression is its result; the safe call above would make it Unit?
        }
        when (STYLE) {
            OptionStyle.PAGE -> OptionDialog.show(context, title, options, selected, pick, disabled())
            OptionStyle.SHEET -> OptionSheet.show(context, options, selected, pick, disabled())
            OptionStyle.CLASSIC -> AlertDialog.Builder(context)
                .setSingleChoiceItems(options.toTypedArray(), options.indexOf(selected)) { dialog, which ->
                    pick(options[which])
                    dialog.dismiss()
                }
                .show()
        }
    }

    companion object {
        /** TEST MODE switch: which picker the hamburger opens. */
        val STYLE = OptionStyle.SHEET
    }
}

/** The forms a `choice` can open its options in. PAGE and SHEET show a radio mark and a name per option; CLASSIC is 7.0.2. */
enum class OptionStyle { PAGE, SHEET, CLASSIC }

/** A label-and-value item. */
class ValueHandle internal constructor(private val card: ValueCardView) {
    var value: String
        get() = card.value
        set(v) { card.value = v }
    var note: String?
        get() = card.description
        set(v) { card.description = v }
}

/** A row that opens something. */
class NavHandle internal constructor(private val card: NavCardView) {
    var subtitle: String?
        get() = card.subtitle
        set(v) { card.subtitle = v }

    /** What a tap does; makes the row tappable. For rows whose target needs more than a screen name. */
    fun onClick(action: () -> Unit) {
        card.navigable = true
        card.onNavigate = action
    }
}

/**
 * A pick-any item, drawn like [ChoiceHandle]'s card: the title with the info icon, a summary line, a hamburger. The options
 * are not in the screen file (they usually depend on the device), so code supplies them when the sheet is opened:
 *
 *     screen.multichoice("exclude-app").onOpen { if (allowed) choose(labels, chosen) { now -> save(now) } }
 *
 * The hamburger or a tap on the card calls the [onOpen] action; code decides whether to open the sheet ([choose]) or to
 * show something else first.
 */
class MultiChoiceHandle internal constructor(private val card: SkeletonCardView, private val context: Context) {
    /** The line under the title ("Chrome, Maps", "No apps selected", …). */
    var summary: String?
        get() = card.metric
        set(v) { card.metric = v }

    private var action: (() -> Unit)? = null

    /** What the hamburger and a tap on the card do. */
    fun onOpen(open: () -> Unit) { action = open }

    /** Opens the bottom sheet: every tap calls [onChange] with the whole chosen set; the sheet stays open until closed. */
    fun choose(options: List<String>, selected: Set<String>, onChange: (Set<String>) -> Unit) {
        OptionSheet.showMany(context, options, selected, onChange)
    }

    internal fun initialise() {
        card.smallInputs = listOf(SkeletonSmallInput.IconButton(SkeletonIcon.HAMBURGER) { action?.invoke() })
        card.setOnClickListener { action?.invoke() }
    }
}

/** A state with a way to open it: the line under the title and the arrow button. */
class StatusHandle internal constructor(private val card: SkeletonCardView) {
    /** The line under the title ("enabled", "disabled", …). Null hides it. */
    var state: String?
        get() = card.metric
        set(v) { card.metric = v }

    /** What the arrow button does; the button shows once this is set. */
    fun onClick(action: () -> Unit) {
        card.smallInputs = listOf(SkeletonSmallInput.IconButton(SkeletonIcon.NAV_ARROW) { action() })
    }
}

/** An empty place for the activity's own view (a `custom` item). */
class SlotHandle internal constructor(val container: FrameLayout)
