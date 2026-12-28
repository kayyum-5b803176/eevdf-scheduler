package com.eevdf.capabilities.designsystem.screens

import android.content.Context
import android.view.View
import android.widget.FrameLayout
import androidx.appcompat.app.AlertDialog
import com.eevdf.capabilities.designsystem.entities.ChipsControl
import com.eevdf.capabilities.designsystem.entities.DurationControl
import com.eevdf.capabilities.designsystem.entities.EntryControl
import com.eevdf.capabilities.designsystem.entities.NumberControl
import com.eevdf.capabilities.designsystem.entities.PickControl
import com.eevdf.capabilities.designsystem.entities.ScaleControl
import com.eevdf.capabilities.designsystem.entities.SelectControl
import com.eevdf.capabilities.designsystem.entities.SkeletonFullInput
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
    internal val sliders = HashMap<String, SliderHandle>()
    internal val multichoices = HashMap<String, MultiChoiceHandle>()
    internal val statuses = HashMap<String, StatusHandle>()
    internal val colors = HashMap<String, ColorHandle>()
    internal val menus = HashMap<String, MenuHandle>()
    internal val buttons = HashMap<String, ButtonHandle>()
    internal val numbers = HashMap<String, NumberHandle>()
    internal val durations = HashMap<String, DurationHandle>()
    internal val texts = HashMap<String, TextHandle>()
    internal val picks = HashMap<String, PickHandle>()
    internal val selects = HashMap<String, SelectHandle>()
    internal val scales = HashMap<String, ScaleHandle>()
    internal val chipsets = HashMap<String, ChipsHandle>()
    /** The view each item with an `id` drew (for a field with `of`, an empty placeholder: use the field's own handle). */
    internal val views = HashMap<String, View>()

    /** The tab bar: hide it, or hear which tab was picked. Present on every screen (blank when the screen has no tabs). */
    val tabs = TabControl()
    internal val slots = HashMap<String, SlotHandle>()
    internal val panels = HashMap<String, PanelHandle>()
    internal val lists = HashMap<String, ListHandle>()
    /** The screen file's `toolbar`, when it has one; the activity puts it into the action bar's menu. */
    internal var toolbarMenu: ToolbarMenu? = null
    internal val calendars = HashMap<String, CalendarHandle>()
    internal val stats = HashMap<String, StatHandle>()
    internal val conditional = ArrayList<Triple<View, String, Boolean>>()   // view, toggle id, shown while ON

    fun toggle(id: String): ToggleHandle = toggles[id] ?: missing("toggle", id)
    fun dropdown(id: String): DropdownHandle = dropdowns[id] ?: missing("dropdown", id)
    fun choice(id: String): ChoiceHandle = choices[id] ?: missing("choice", id)
    fun value(id: String): ValueHandle = values[id] ?: missing("value", id)
    fun nav(id: String): NavHandle = navs[id] ?: missing("nav", id)
    fun slider(id: String): SliderHandle = sliders[id] ?: missing("slider", id)
    fun multichoice(id: String): MultiChoiceHandle = multichoices[id] ?: missing("multichoice", id)
    fun status(id: String): StatusHandle = statuses[id] ?: missing("status", id)
    fun color(id: String): ColorHandle = colors[id] ?: missing("color", id)
    fun menu(id: String): MenuHandle = menus[id] ?: missing("menu", id)
    fun button(id: String): ButtonHandle = buttons[id] ?: missing("button", id)
    fun number(id: String): NumberHandle = numbers[id] ?: missing("number", id)
    fun duration(id: String): DurationHandle = durations[id] ?: missing("duration", id)
    fun slot(id: String): SlotHandle = slots[id] ?: missing("custom", id)
    fun panel(id: String): PanelHandle = panels[id] ?: missing("panel", id)
    fun list(id: String): ListHandle = lists[id] ?: missing("list", id)
    /** A toolbar `action` (a button in the bar with a count badge). */
    fun action(id: String): ToolbarActionHandle = toolbarMenu?.actions?.get(id) ?: missing("toolbar action", id)
    /** A toolbar `item` (an entry of the overflow menu). */
    fun menuItem(id: String): MenuItemHandle = toolbarMenu?.items?.get(id) ?: missing("toolbar item", id)
    fun calendar(id: String): CalendarHandle = calendars[id] ?: missing("calendar", id)
    fun stat(id: String): StatHandle = stats[id] ?: missing("stat", id)
    fun text(id: String): TextHandle = texts[id] ?: missing("text", id)
    fun pick(id: String): PickHandle = picks[id] ?: missing("pick", id)
    fun select(id: String): SelectHandle = selects[id] ?: missing("select", id)
    fun scale(id: String): ScaleHandle = scales[id] ?: missing("scale", id)
    fun chips(id: String): ChipsHandle = chipsets[id] ?: missing("chips", id)

    /** Shows or hides a whole item (a card) by its id, from code (for example a card that only applies to groups). */
    fun visible(id: String, on: Boolean) {
        (views[id] ?: missing("item", id)).visibility = if (on) View.VISIBLE else View.GONE
    }

    /** Scrolls the page so the item with [id] is on screen (used to show where a problem is). */
    fun reveal(id: String) {
        val v = views[id] ?: return
        v.post { v.requestRectangleOnScreen(android.graphics.Rect(0, 0, v.width, v.height), false) }
    }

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

    /** Text after the state on the line under the title ("enabled · 411 × 842"). Null shows the state alone. */
    var detail: String? = null
        set(value) { field = value; show() }

    private var listener: ((Boolean) -> Unit)? = null
    private var menu: (() -> Unit)? = null
    private val icons = ArrayList<Pair<SkeletonIcon, () -> Unit>>()
    private val green = HashSet<SkeletonIcon>()
    private var actionIcon: SkeletonIcon? = null
    private var action: (() -> Unit)? = null

    /** Shows [get]'s value now and calls [set] each time the user flips it. */
    fun bind(get: () -> Boolean, set: (Boolean) -> Unit) {
        listener = set
        checked = get()
        screen.refreshVisibility()
    }

    /** Called after the user flips it (not when code sets [checked]). */
    fun onChange(l: (Boolean) -> Unit) { listener = l }

    /** Adds a hamburger beside the switch for settings that belong to this one; it is dimmed while the switch is off. */
    fun onMenu(action: () -> Unit) { menu = action; show() }

    /** Adds an icon button beside the switch that runs [run] (for example [SkeletonIcon.SYNC]); it is hidden while the switch is off. */
    fun onAction(icon: SkeletonIcon, run: () -> Unit) { actionIcon = icon; action = run; show() }

    /**
     * Adds an icon button beside the switch that runs [run]; it stays visible and is dimmed while the switch is off. Call it once
     * per icon: each icon opens its own menu. They show in the order added, after [onAction] and [onMenu] and before the switch.
     */
    fun onIcon(icon: SkeletonIcon, run: () -> Unit) { icons += icon to run; show() }

    /** Draws the icon added with [onIcon] green while [good] is true (for example the accessibility icon while the service is on). */
    fun mark(icon: SkeletonIcon, good: Boolean) {
        if (good) green += icon else green -= icon
        show()
    }

    private fun show() {
        card.metric = if (checked) "enabled" + (detail?.let { " · $it" } ?: "") else "disabled"
        // Rebuilt with the new state each time, so the switch and the state line cannot disagree.
        val inputs = ArrayList<SkeletonSmallInput>()
        if (checked) action?.let { run -> inputs += SkeletonSmallInput.IconButton(actionIcon ?: SkeletonIcon.SYNC) { run() } }
        menu?.let { open -> inputs += SkeletonSmallInput.IconButton(SkeletonIcon.HAMBURGER, enabled = checked) { open() } }
        for ((icon, run) in icons) inputs += SkeletonSmallInput.IconButton(icon, enabled = checked, positive = icon in green) { run() }
        inputs += SkeletonSmallInput.Toggle(checked = checked, onChange = { now ->
            checked = now
            listener?.invoke(now)
            screen.refreshVisibility()
        })
        card.smallInputs = inputs
    }

    /** Puts a field inside this toggle's card (a field with `of`). The card closes it while the switch is off. */
    internal fun hold(field: SkeletonFullInput) { card.addField(field) }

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

    private var previewAction: (() -> Unit)? = null
    private var extraIcon: SkeletonIcon? = null
    private var extraAction: (() -> Unit)? = null

    /** A short note after the value on row 2 ("Material · Material 2"). Null shows the value alone. */
    var note: String? = null
        set(v) { field = v; show() }

    /** False hides the extra icon added with [onExtra] (for example while the picked option has nothing to configure). */
    var extraVisible: Boolean = true
        set(v) { field = v; show() }

    /** Adds an icon between the preview icon and the hamburger that runs [action]; [extraVisible] decides whether it shows. */
    fun onExtra(icon: SkeletonIcon, action: () -> Unit) { extraIcon = icon; extraAction = action; show() }

    /** Adds a preview icon beside the hamburger; [action] runs when it is tapped (for example, to play the chosen pattern). */
    fun onPreview(action: () -> Unit) { previewAction = action; show() }

    private fun show() {
        val line = selected?.let { it + (note?.let { n -> " · $n" } ?: "") }
        if (STYLE != OptionStyle.CLASSIC) card.metric = line else card.subtitle = line   // row 2
        // Row 3 of the card: the hamburger (after the preview icon, if any). The whole card opens the options too.
        val buttons = ArrayList<SkeletonSmallInput>()
        previewAction?.let { run -> buttons += SkeletonSmallInput.IconButton(SkeletonIcon.PREVIEW) { run() } }
        val extra = extraIcon
        val extraRun = extraAction
        if (extra != null && extraRun != null && extraVisible) buttons += SkeletonSmallInput.IconButton(extra) { extraRun() }
        buttons += SkeletonSmallInput.IconButton(SkeletonIcon.HAMBURGER) { open() }
        card.smallInputs = buttons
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
 * A number in a range, drawn as a skeleton card: the title (and the info icon), the value as a line (what it says is up to
 * code: [format]) and the slider. The value is saved as the user moves it.
 *
 *     screen.slider("volume").bind({ prefs.volume }, { prefs.volume = it }) { "$it%" }
 */
class SliderHandle internal constructor(
    private val card: SkeletonCardView,
    private val min: Float,
    private val max: Float,
    private val step: Float,
) {
    private var current = min

    /** False dims the slider and ignores touches (for example while another setting decides the value). */
    var enabled: Boolean = true
        set(v) { field = v; draw() }
    private var format: (Int) -> String = { it.toString() }
    private var listener: ((Int) -> Unit)? = null

    /** Moves the slider to [v] and rewrites the line. Not reported to the listener. */
    fun move(v: Int) { current = v.toFloat().coerceIn(min, max); draw() }

    /** Shows [get]'s value now and calls [set] on every move; [format] writes the line ("80%", "1 min", …). */
    fun bind(get: () -> Int, set: (Int) -> Unit, format: (Int) -> String = { it.toString() }) {
        this.format = format
        listener = set
        move(get())
    }

    /** Rewrites the line with the current format (use when what [format] reads has changed). */
    fun refresh() = draw()

    private fun draw() {
        card.metric = format(current.toInt())
        // Rebuilt for the new position; while the user drags, only the line changes (see below).
        card.fullInput = SkeletonFullInput.Slider(min, max, step, current, enabled) { v ->
            current = v
            card.metric = format(v.toInt())
            listener?.invoke(v.toInt())
            Unit   // the safe call above would make the lambda's result Unit?
        }
    }

    internal fun initialise() = draw()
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

/** A state with a way to open it: the line under the title and one icon button. */
class StatusHandle internal constructor(private val card: SkeletonCardView) {
    /** The line under the title ("enabled", "disabled", …). Null hides it. */
    var state: String?
        get() = card.metric
        set(v) { card.metric = v }

    /** False dims the button and ignores taps (for example while the card's work is running). */
    var enabled: Boolean = true
        set(v) { field = v; draw() }

    private var icon = SkeletonIcon.NAV_ARROW
    private var action: (() -> Unit)? = null

    /** What the arrow button does; the button shows once this is set. */
    fun onClick(action: () -> Unit) = onClick(SkeletonIcon.NAV_ARROW, action)

    /** Like [onClick], with another icon (for example [SkeletonIcon.EXPORT]). */
    fun onClick(icon: SkeletonIcon, action: () -> Unit) {
        this.icon = icon
        this.action = action
        draw()
    }

    private val icons = ArrayList<Pair<SkeletonIcon, () -> Unit>>()

    /** Adds another icon button, before the one of [onClick] (7.86.0). */
    fun onIcon(icon: SkeletonIcon, run: () -> Unit) { icons += icon to run; draw() }

    private fun draw() {
        val last = action?.let { listOf(icon to it) }.orEmpty()
        card.smallInputs = (icons + last).map { (icon, run) -> SkeletonSmallInput.IconButton(icon, enabled = enabled) { run() } }
    }
}

/** A colour setting: the line under the title names the colour, and the button beside it shows the colour and opens the palette. */
class ColorHandle internal constructor(private val card: SkeletonCardView) {
    /** The line under the title ("Azure · 800", "Look's own"). */
    var state: String?
        get() = card.metric
        set(v) { card.metric = v }

    private var color = 0
    private var action: (() -> Unit)? = null

    /** The colour the button shows. */
    fun show(argb: Int) { color = argb; draw() }

    /** What a tap on the button does; the button shows once this is set. */
    fun onClick(action: () -> Unit) { this.action = action; draw() }

    private fun draw() {
        val run = action ?: return
        card.smallInputs = listOf(SkeletonSmallInput.ColorButton(color) { run() })
    }
}

/**
 * A `panel` card: its [container] is where code puts rows, a chart or a calendar, and [empty] is a centered note shown instead
 * when there is nothing to draw (hidden until [showEmpty] is called with a message).
 */
class PanelHandle internal constructor(
    private val card: com.eevdf.capabilities.designsystem.output.SkeletonCardView,
    val container: android.widget.LinearLayout,
    val empty: android.widget.TextView,
    private val chartHeight: Int,
) {
    /** Puts a chart in the card at the height the screen file chose (`chart: standard|tall`); the design system owns the size. */
    fun <T : View> addChart(chart: T): T {
        container.addView(chart, android.widget.LinearLayout.LayoutParams(android.view.ViewGroup.LayoutParams.MATCH_PARENT, chartHeight))
        return chart
    }

    /** Puts ‹ and › at the end of the card's title row; null draws that one dimmed. */
    fun steps(back: (() -> Unit)?, forward: (() -> Unit)?) {
        card.titleIcons = listOf(
            SkeletonSmallInput.IconButton(SkeletonIcon.CHEVRON_LEFT, enabled = back != null) { back?.invoke() },
            SkeletonSmallInput.IconButton(SkeletonIcon.CHEVRON_RIGHT, enabled = forward != null) { forward?.invoke() },
        )
    }

    /** Takes ‹ and › away. */
    fun noSteps() { card.titleIcons = emptyList() }

    /** Replaces the card's content with [items] as rows; with none, shows [emptyText] instead. */
    fun rows(items: List<PanelRow>, emptyText: String) {
        PanelRows.fill(container, items)
        showEmpty(if (items.isEmpty()) emptyText else null)
    }

    /** Shows [message] under the container, or hides the note when it is null. */
    fun showEmpty(message: String?) {
        empty.text = message ?: ""
        empty.visibility = if (message == null) View.GONE else View.VISIBLE
    }

    /** Hides or shows the whole card. */
    var visible: Boolean
        get() = card.visibility == View.VISIBLE
        set(v) { card.visibility = if (v) View.VISIBLE else View.GONE }

    /** The card's title. */
    var title: String
        get() = card.title
        set(v) { card.title = v }
}

/** A `calendar` card: [grid] draws the month ([com.eevdf.capabilities.designsystem.output.CalendarGrid.show]); the title and visibility follow the card. */
class CalendarHandle internal constructor(private val card: com.eevdf.capabilities.designsystem.output.SkeletonCardView, val grid: com.eevdf.capabilities.designsystem.output.CalendarGrid) {
    var visible: Boolean
        get() = card.visibility == View.VISIBLE
        set(v) { card.visibility = if (v) View.VISIBLE else View.GONE }
}

/** One figure of a `stat` group. */
class StatHandle internal constructor(private val view: android.widget.TextView) {
    var value: String
        get() = view.text.toString()
        set(v) { view.text = v }
}

/** An empty place for the activity's own view (a `custom` item). */
class SlotHandle internal constructor(val container: FrameLayout)

/**
 * A card with a line that code writes and a row of icon buttons that code adds, each opening its own sheet. With `entry` in
 * the screen file it also has a one-line text field under the title.
 *
 *     val task = screen.menu("task")
 *     task.metric = "process:101 · root level"
 *     task.icon(SkeletonIcon.FOLDER) { chooseParent() }
 *     task.entry.onChange { name = it }
 */
class MenuHandle internal constructor(private val card: SkeletonCardView, private val control: EntryControl?) {
    private val icons = ArrayList<MenuIcon>()

    /** Puts a field inside this menu's card (a field with `of`), under the entry if there is one. */
    internal fun hold(field: SkeletonFullInput) { card.addField(field) }

    /** The line under the title (or under the field). One short line. Null hides it. */
    var metric: String?
        get() = card.metric
        set(v) { card.metric = v }

    /** The text field, for a card whose screen file has `entry`. Asking for it on a card without one is a mistake. */
    val entry: EntryControl get() = control ?: error("this menu has no 'entry' in the screen file")

    /** Adds an icon button at the end of the row and returns it, so code can dim it or draw it green later. */
    fun icon(icon: SkeletonIcon, onClick: () -> Unit): MenuIcon {
        val added = MenuIcon(icon, onClick) { draw() }
        icons += added
        draw()
        return added
    }

    private fun draw() {
        card.smallInputs = icons.map { SkeletonSmallInput.IconButton(it.icon, enabled = it.enabled, positive = it.good) { it.onClick() } }
    }
}

/** One icon of a [MenuHandle]. */
class MenuIcon internal constructor(
    internal val icon: SkeletonIcon,
    internal val onClick: () -> Unit,
    private val redraw: () -> Unit,
) {
    /** False dims the icon and ignores taps. */
    var enabled: Boolean = true
        set(v) { if (field != v) { field = v; redraw() } }

    /** True draws it green (a good state). */
    var good: Boolean = false
        set(v) { if (field != v) { field = v; redraw() } }
}

/** A button of the screen's bottom bar (or a row of the body): code sets what it does and whether it can be tapped. */
class ButtonHandle internal constructor(private val view: android.widget.Button) {
    fun onClick(action: () -> Unit) { view.setOnClickListener { action() } }

    /** The button's text, for a label that carries a count ("Filter (2)"). */
    var label: String
        get() = view.text.toString()
        set(v) { view.text = v }

    var enabled: Boolean
        get() = view.isEnabled
        set(v) { view.isEnabled = v }
}

/** The screen's tab bar. */
class TabControl internal constructor() {
    private var bar: android.view.View? = null
    private var listener: ((Int) -> Unit)? = null
    private var shown = true

    /** False hides the tab bar (the first tab's items stay on screen). For a screen whose second tab only sometimes applies. */
    var visible: Boolean
        get() = shown
        set(v) { shown = v; bar?.visibility = if (v) android.view.View.VISIBLE else android.view.View.GONE }

    /** Called with the tab's position each time the user picks a tab. */
    fun onSelect(l: (Int) -> Unit) { listener = l }

    /** Picks the tab at [position], as if the user had tapped it. */
    fun select(position: Int) { (bar as? com.google.android.material.tabs.TabLayout)?.getTabAt(position)?.select() }

    internal fun attach(view: android.view.View) { bar = view; view.visibility = if (shown) android.view.View.VISIBLE else android.view.View.GONE }
    internal fun picked(position: Int) { listener?.invoke(position) }
}

/**
 * A whole number in a field (a `number` item). The theme decides how it is drawn: a plain field, a field with a suffix, steppers.
 *
 *     screen.number("share").bind({ prefs.share }, { prefs.share = it })
 */
class NumberHandle internal constructor(private val control: NumberControl) {
    /** False hides the field (its card keeps the others). */
    var visible: Boolean
        get() = control.visible
        set(v) { control.visible = v }

    /** What the field holds; null while it is empty. Setting it does not call the listener. */
    var value: Int?
        get() = control.value
        set(v) = control.set(v)

    /** A message under the field; null clears it. */
    var error: String?
        get() = control.error
        set(v) { control.error = v }

    /** Called with the new value each time the person edits or steps the field (not when code sets [value]). */
    fun onChange(l: (Int?) -> Unit) = control.onChange(l)

    /** Shows [get]'s value now and calls [set] on each edit. */
    fun bind(get: () -> Int?, set: (Int?) -> Unit) {
        control.set(get())
        control.onChange(set)
    }
}

/** A length of time in whole seconds (a `duration` item), drawn as the theme arranges hours, minutes and seconds. */
class DurationHandle internal constructor(private val control: DurationControl) {
    /** False hides the field (its card keeps the others). */
    var visible: Boolean
        get() = control.visible
        set(v) { control.visible = v }

    /** The whole length in seconds. Setting it does not call the listener. */
    var seconds: Int
        get() = control.seconds
        set(v) = control.set(v)

    /** A message under the time; null clears it. */
    var error: String?
        get() = control.error
        set(v) { control.error = v }

    /** Called with the new total each time the person edits a part (not when code sets [seconds]). */
    fun onChange(l: (Int) -> Unit) = control.onChange(l)

    /** Shows [get]'s value now and calls [set] on each edit. */
    fun bind(get: () -> Int, set: (Int) -> Unit) {
        control.set(get())
        control.onChange(set)
    }
}

/** A line of text typed in a field (a `text` item). Same shape as a menu's `entry`. */
class TextHandle internal constructor(private val control: EntryControl) {
    /** What the field holds. Setting it does not call the listener. */
    var text: String
        get() = control.text
        set(v) = control.set(v)

    var error: String?
        get() = control.error
        set(v) { control.error = v }

    var visible: Boolean
        get() = control.visible
        set(v) { control.visible = v }

    /** Called with the new text each time the person edits the field (not when code sets [text]). */
    fun onChange(l: (String) -> Unit) = control.onChange(l)

    fun focus() = control.focus()

    /** Shows [get]'s value now and calls [set] on each edit. */
    fun bind(get: () -> String, set: (String) -> Unit) {
        control.set(get())
        control.onChange(set)
    }
}

/** A read-only field whose tap runs code (a `pick` item): code sets what it shows and what a tap does. */
class PickHandle internal constructor(private val control: PickControl) {
    var text: String
        get() = control.text
        set(v) = control.set(v)

    var visible: Boolean
        get() = control.visible
        set(v) { control.visible = v }

    /** What a tap on the field does. */
    fun onTap(action: () -> Unit) = control.onTap(action)

    /** An error line under the field; null clears it. */
    var error: String?
        get() = control.entry.error
        set(v) { control.entry.error = v }
}

/** A pick-one drop-down box inside a card (a `select` item). */
class SelectHandle internal constructor(private val control: SelectControl) {
    /** The options, in the order the screen file lists them. */
    val options: List<String> get() = control.options

    /** The chosen option. Setting it does not call the listener. */
    var selected: String?
        get() = control.selected
        set(v) = control.set(v)

    var visible: Boolean
        get() = control.visible
        set(v) { control.visible = v }

    fun onChange(l: (String) -> Unit) = control.onChange(l)

    /** Shows [get]'s value now and calls [set] each time the person picks. */
    fun bind(get: () -> String?, set: (String) -> Unit) {
        control.set(get())
        control.onChange(set)
    }
}

/** A labelled slider inside a card (a `scale` item): a whole number in a range. */
class ScaleHandle internal constructor(private val control: ScaleControl) {
    /** The number. Setting it does not call the listener. */
    var value: Int
        get() = control.value
        set(v) = control.set(v)

    var enabled: Boolean
        get() = control.enabled
        set(v) { control.enabled = v }

    var visible: Boolean
        get() = control.visible
        set(v) { control.visible = v }

    /** How the number reads next to the label ("3", "50%"). */
    fun format(f: (Int) -> String) { control.format = f }

    fun onChange(l: (Int) -> Unit) = control.onChange(l)

    /** Shows [get]'s value now and calls [set] on every move. */
    fun bind(get: () -> Int, set: (Int) -> Unit) {
        control.set(get())
        control.onChange(set)
    }
}

/** A row of tick chips inside a card (a `chips` item). */
class ChipsHandle internal constructor(private val control: ChipsControl) {
    /** The options that are on. Setting it does not call the listener. */
    var selected: Set<String>
        get() = control.selected
        set(v) = control.set(v)

    var visible: Boolean
        get() = control.visible
        set(v) { control.visible = v }

    fun onChange(l: (Set<String>) -> Unit) = control.onChange(l)
}
