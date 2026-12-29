package com.eevdf.capabilities.designsystem.entities

/**
 * EXPERIMENTAL — describes one instance of the proposed unified skeleton
 * card: 4 fixed, ordered slots (title, subtitle, metric, input), where a
 * card only shows the slots it needs but never reorders them.
 *
 * Slot 4 (input) splits into two row KINDS, not just widget types:
 *   - [fullInput] — a slider or a native dropdown box. Owns the whole row;
 *     at most one, since only one thing can own a full-width row.
 *   - [smallInputs] — compact tappable controls: a real native Material
 *     switch, or an icon-only button. Several can sit side by side in
 *     their own, separate row. [SkeletonSmallInput.IconButton] is
 *     icon-only, no text label, same convention the real task card's
 *     action row already uses — but [SkeletonSmallInput.Toggle] renders
 *     as the actual native switch widget, not an icon standing in for one.
 * A card can have one, the other, both (stacked, full row first), or
 * neither.
 *
 * Demo-only right now — wired up on the Layout demo page's existing
 * "template" tab, alongside the 4 real templates, at the same live scale.
 */
data class SkeletonCardEntity(
    /** Slot 1 [F]. */
    val title: String,
    /** Slot 2 [O] — subtitle / category / group. */
    val subtitle: String? = null,
    /** Slot 3 [O] — a changeable/dynamic readout. */
    val metric: String? = null,
    /** Slot 4a [O] — the one full-width control, if this card has one. */
    val fullInput: SkeletonFullInput? = null,
    /** Slot 4b [O] — compact tappable controls, right-aligned, in sequence. */
    val smallInputs: List<SkeletonSmallInput> = emptyList(),
    /**
     * Slot 1 add-on [O] — an explanation kept off the card. When set, the title row ends with the universal
     * info icon; tapping it slides up an `InfoSheet` (this card's title and this text) from the bottom. Use it
     * instead of [subtitle] when the description is longer than a line or only needed once. Blank lines in the
     * text start new paragraphs. Null (the default) leaves the card exactly as it was.
     */
    val info: String? = null,
)

/** A full-width input — owns its entire row. At most one per card. */
sealed class SkeletonFullInput {
    data class Slider(
        val valueFrom: Float,
        val valueTo: Float,
        val stepSize: Float,
        val value: Float,
        /** False draws the slider dimmed and ignores touches. */
        val enabled: Boolean = true,
        val onValueChange: ((Float) -> Unit)? = null,
    ) : SkeletonFullInput()

    /** A one-line text field inside the card. Its text and error are read and set through [control]. */
    data class Entry(
        val hint: String,
        val control: EntryControl,
        /** True opens the number keyboard (digits and a decimal point). */
        val numeric: Boolean = false,
    ) : SkeletonFullInput()

    /** Several fields one under the other in the one full-width row (a card that holds more than one field). */
    data class Stack(val parts: List<SkeletonFullInput>) : SkeletonFullInput()

    /** A read-only field with the look of a text field; a tap runs the control's tap action (a picker, a dialog). */
    data class Pick(val hint: String, val control: PickControl) : SkeletonFullInput()

    /** A pick-one box of options. */
    data class Select(val hint: String, val control: SelectControl) : SkeletonFullInput()

    /** A slider with its label and value on a line above it. */
    data class Scale(val label: String, val control: ScaleControl) : SkeletonFullInput()

    /** A row of tick chips, any number of them on. */
    data class Chips(val control: ChipsControl) : SkeletonFullInput()

    /** A whole number in a field (a stepper, a suffix or an icon too, as the theme draws it). Its value is read and set through [control]. */
    data class Number(
        val hint: String,
        val unit: String?,
        val control: NumberControl,
    ) : SkeletonFullInput()

    /** A length of time as hours, minutes and seconds (fields, steppers or wheels, as the theme draws it). Read and set through [control]. */
    data class Duration(
        val hint: String,
        val control: DurationControl,
    ) : SkeletonFullInput()

    /** Renders as the complete native dropdown box, not a compact form. */
    data class Dropdown(
        val options: List<String>,
        val selected: String? = null,
        val onSelect: ((String) -> Unit)? = null,
    ) : SkeletonFullInput()
}

/** One compact tappable control. Several may appear in the same row. */
sealed class SkeletonSmallInput {
    /** Renders as the real native Material switch — not an icon. */
    data class Toggle(
        val checked: Boolean,
        val onChange: ((Boolean) -> Unit)? = null,
    ) : SkeletonSmallInput()

    /** A single icon-only button — hamburger, nav-arrow, preview, export, or any future icon. */
    data class IconButton(
        val icon: SkeletonIcon,
        /** False draws it dimmed and ignores taps. */
        val enabled: Boolean = true,
        /** True draws the icon green (a good state, for example a permission that is granted). */
        val positive: Boolean = false,
        // Last, so a call can end with a trailing lambda: IconButton(icon) { … }.
        val onClick: () -> Unit,
    ) : SkeletonSmallInput()

    /** A button that shows a colour (an ARGB value) instead of an icon; a tap runs [onClick]. */
    data class ColorButton(
        val color: Int,
        val onClick: () -> Unit,
    ) : SkeletonSmallInput()
}

/**
 * The fixed, closed set of icons this experimental card can show — never a
 * raw drawable resource id crossing the entity boundary, same discipline
 * as every other entity in this module carrying no Android types.
 *
 * NAV_ARROW is for a card that navigates to a different page/Activity —
 * unused by any of the current demo cards (none of them change screens),
 * kept in reserve for the day a demo card mirrors a real page-jumping row.
 * HAMBURGER is for a card whose icon opens something IN PLACE (a dialog,
 * an expansion) without changing pages — see Exclude App.
 */
enum class SkeletonIcon { NAV_ARROW, HAMBURGER, PREVIEW, EXPORT, SHARE, SYNC, ACCESSIBILITY, MOVE, APPS,
    DESCRIPTION, FOLDER, PERSON, TUNE, CLOCK, MOON, REPEAT, HOURGLASS, PERCENT, LAYERS, SETTINGS, PALETTE, CHEVRON_LEFT, CHEVRON_RIGHT, CHECK, SD_CARD, COPY }

/**
 * The handle on an [SkeletonFullInput.Entry]: code reads [text], sets it with [set] (which does not call [onChange]), shows
 * an error under the field with [error] and moves the cursor into it with [focus]. The view fills in the three hooks when
 * it is built; no Android type crosses this boundary.
 */
open class FieldControl {
    /** False hides the field (the card keeps its other fields). */
    var visible: Boolean = true
        set(v) { field = v; applyVisible(v) }

    internal var applyVisible: (Boolean) -> Unit = {}
}

class EntryControl : FieldControl() {
    /** What the field holds now. */
    var text: String = ""
        private set

    /** Called after the user edits the text (not after [set]). */
    private var listener: ((String) -> Unit)? = null

    /** Called with the new text each time the person edits the field (not when code calls [set]). */
    fun onChange(l: (String) -> Unit) { listener = l }

    internal var write: (String) -> Unit = {}
    internal var showError: (String?) -> Unit = {}
    internal var takeFocus: () -> Unit = {}

    /** Puts [value] in the field without reporting it as an edit. */
    fun set(value: String) { text = value; write(value) }

    /** Shows [message] under the field; null clears it. */
    var error: String? = null
        set(value) { field = value; showError(value) }

    fun focus() = takeFocus()

    internal var submit: (() -> Unit)? = null
        private set
    internal var showSubmit: () -> Unit = {}

    /** Puts an arrow inside the field, at its right end. A tap on it, or Done on the keyboard, calls [l] (7.79.0). */
    fun onSubmit(l: () -> Unit) { submit = l; showSubmit() }

    /** The view reports each edit here. */
    internal fun edited(value: String) { text = value; listener?.invoke(value) }
}

/**
 * The handle on a [SkeletonFullInput.Number]: code reads [value] (null while the field is empty), sets it with [set] (which does
 * not call [onChange]) and shows an error with [error]. [min] and [max] are what a stepper stays between; typing is not clamped,
 * so code decides what an out-of-range number means.
 */
class NumberControl(val min: Int = 0, val max: Int = 9999) : FieldControl() {
    var value: Int? = null
        private set

    private var listener: ((Int?) -> Unit)? = null

    /** Called with the new value each time the person edits the field or steps it (not when code calls [set]). */
    fun onChange(l: (Int?) -> Unit) { listener = l }

    internal var write: (Int?) -> Unit = {}
    internal var showError: (String?) -> Unit = {}

    /** Puts [v] in the field without reporting it as an edit. */
    fun set(v: Int?) { value = v; write(v) }

    var error: String? = null
        set(v) { field = v; showError(v) }

    /** The view reports each edit here. */
    internal fun edited(v: Int?) { value = v; listener?.invoke(v) }
}

/** The handle on a [SkeletonFullInput.Duration]: the length of time in whole seconds. */
class DurationControl : FieldControl() {
    var seconds: Int = 0
        private set

    private var listener: ((Int) -> Unit)? = null

    /** Called with the new total each time the person edits a part (not when code calls [set]). */
    fun onChange(l: (Int) -> Unit) { listener = l }

    internal var write: (Int) -> Unit = {}
    internal var showError: (String?) -> Unit = {}

    /** Puts [total] seconds in the fields without reporting it as an edit. */
    fun set(total: Int) { seconds = total.coerceAtLeast(0); write(seconds) }

    var error: String? = null
        set(v) { field = v; showError(v) }

    /** The view reports each edit here. */
    internal fun edited(total: Int) { seconds = total.coerceAtLeast(0); listener?.invoke(seconds) }
}

/** The handle on a [SkeletonFullInput.Pick]: code sets the [text] shown and what a tap does. */
class PickControl : FieldControl() {
    var text: String = ""
        private set

    /** The read-only field the view draws is a text field; this is its handle. */
    internal val entry = EntryControl()

    internal var write: (String) -> Unit = {}
    private var tap: (() -> Unit)? = null

    /** Shows [value] in the field. */
    fun set(value: String) { text = value; write(value) }

    /** What a tap on the field does. */
    fun onTap(action: () -> Unit) { tap = action }

    internal fun tapped() { tap?.invoke() }
}

/** The handle on a [SkeletonFullInput.Select]: the options and the chosen one. */
class SelectControl(val options: List<String>) : FieldControl() {
    var selected: String? = options.firstOrNull()
        private set

    private var listener: ((String) -> Unit)? = null
    internal var write: (String?) -> Unit = {}

    /** Shows [value] as chosen without reporting it as a pick. */
    fun set(value: String?) { selected = value; write(value) }

    /** Called with the option each time the person picks one (not when code calls [set]). */
    fun onChange(l: (String) -> Unit) { listener = l }

    internal fun picked(value: String) { selected = value; listener?.invoke(value) }
}

/** The handle on a [SkeletonFullInput.Scale]: a whole number between [min] and [max]. */
class ScaleControl(val min: Float, val max: Float, val step: Float) : FieldControl() {
    var value: Int = min.toInt()
        private set

    /** How the number reads next to the label ("3", "50%"). */
    var format: (Int) -> String = { it.toString() }

    private var listener: ((Int) -> Unit)? = null
    internal var write: (Int) -> Unit = {}
    internal var writeEnabled: (Boolean) -> Unit = {}

    /** False dims the slider and ignores touches. */
    var enabled: Boolean = true
        set(v) { field = v; writeEnabled(v) }

    /** Moves the slider without reporting it as an edit. */
    fun set(v: Int) { value = v.coerceIn(min.toInt(), max.toInt()); write(value) }

    /** Called with the number each time the person moves the slider (not when code calls [set]). */
    fun onChange(l: (Int) -> Unit) { listener = l }

    internal fun edited(v: Int) { value = v; listener?.invoke(v) }
}

/** The handle on a [SkeletonFullInput.Chips]: which of the [options] are on. */
class ChipsControl(val options: List<String>) : FieldControl() {
    var selected: Set<String> = emptySet()
        private set

    private var listener: ((Set<String>) -> Unit)? = null
    internal var write: (Set<String>) -> Unit = {}

    /** Sets which chips are on without reporting it as an edit. */
    fun set(on: Set<String>) { selected = on; write(on) }

    /** Called with the whole set each time the person ticks or unticks a chip (not when code calls [set]). */
    fun onChange(l: (Set<String>) -> Unit) { listener = l }

    internal fun edited(on: Set<String>) { selected = on; listener?.invoke(on) }
}
