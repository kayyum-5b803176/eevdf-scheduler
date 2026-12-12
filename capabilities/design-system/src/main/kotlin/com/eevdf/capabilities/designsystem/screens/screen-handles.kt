package com.eevdf.capabilities.designsystem.screens

import android.content.Context
import android.view.View
import android.widget.FrameLayout
import androidx.appcompat.app.AlertDialog
import com.eevdf.capabilities.designsystem.entities.SkeletonIcon
import com.eevdf.capabilities.designsystem.entities.SkeletonSmallInput
import com.eevdf.capabilities.designsystem.output.DropdownCardView
import com.eevdf.capabilities.designsystem.output.NavCardView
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
    internal val slots = HashMap<String, SlotHandle>()
    internal val conditional = ArrayList<Triple<View, String, Boolean>>()   // view, toggle id, shown while ON

    fun toggle(id: String): ToggleHandle = toggles[id] ?: missing("toggle", id)
    fun dropdown(id: String): DropdownHandle = dropdowns[id] ?: missing("dropdown", id)
    fun choice(id: String): ChoiceHandle = choices[id] ?: missing("choice", id)
    fun value(id: String): ValueHandle = values[id] ?: missing("value", id)
    fun nav(id: String): NavHandle = navs[id] ?: missing("nav", id)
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

/** A pick-one item that shows its current value and opens a bare radio list. */
class ChoiceHandle internal constructor(
    private val card: SkeletonCardView,
    private val options: List<String>,
    private val context: Context,
) {
    var selected: String? = null
        set(value) { field = value; show() }
    private var listener: ((String) -> Unit)? = null

    /** Shows [get]'s value now and calls [set] each time the user picks an option. */
    fun bind(get: () -> String?, set: (String) -> Unit) {
        listener = set
        selected = get()
    }

    private fun show() {
        card.subtitle = selected
        // Row 3 of the card: the hamburger that opens the list. The whole card opens it too.
        card.smallInputs = listOf(SkeletonSmallInput.IconButton(SkeletonIcon.HAMBURGER) { open() })
    }

    internal fun initialise() {
        show()
        card.setOnClickListener { open() }
    }

    /** Radio list only: no title, no Cancel or Save. Picking an option saves it and closes; outside the list cancels. */
    private fun open() {
        AlertDialog.Builder(context)
            .setSingleChoiceItems(options.toTypedArray(), options.indexOf(selected)) { dialog, which ->
                val picked = options[which]
                selected = picked
                listener?.invoke(picked)
                dialog.dismiss()
            }
            .show()
    }
}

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

/** An empty place for the activity's own view (a `custom` item). */
class SlotHandle internal constructor(val container: FrameLayout)
