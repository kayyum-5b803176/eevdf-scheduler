package com.eevdf.capabilities.designsystem.screens

import android.content.Context
import android.content.Intent
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.widget.Toolbar
import androidx.core.content.ContextCompat
import com.eevdf.capabilities.designsystem.R
import com.eevdf.capabilities.designsystem.entities.DropdownCardEntity
import com.eevdf.capabilities.designsystem.entities.DurationControl
import com.eevdf.capabilities.designsystem.entities.EntryControl
import com.eevdf.capabilities.designsystem.entities.ChipsControl
import com.eevdf.capabilities.designsystem.output.Look
import com.eevdf.capabilities.designsystem.output.CalendarGrid
import com.eevdf.capabilities.designsystem.output.StatTiles
import com.eevdf.capabilities.designsystem.output.ThemedChrome
import com.eevdf.capabilities.designsystem.entities.NumberControl
import com.eevdf.capabilities.designsystem.entities.PickControl
import com.eevdf.capabilities.designsystem.entities.ScaleControl
import com.eevdf.capabilities.designsystem.entities.SelectControl
import com.eevdf.capabilities.designsystem.entities.SkeletonFullInput
import com.eevdf.capabilities.designsystem.entities.NavCardEntity
import com.eevdf.capabilities.designsystem.entities.SkeletonCardEntity
import com.eevdf.capabilities.designsystem.entities.ValueCardEntity
import com.eevdf.capabilities.designsystem.renderers.renderDropdownCard
import com.eevdf.capabilities.designsystem.renderers.renderNavCard
import com.eevdf.capabilities.designsystem.renderers.renderSkeletonCard
import com.eevdf.capabilities.designsystem.renderers.renderValueCard
import com.google.android.material.button.MaterialButton
import com.google.android.material.tabs.TabLayout

/** A built screen: the view to show, its toolbar, and the handles for code to bind to. */
class BuiltScreen internal constructor(val root: View, val toolbar: Toolbar, val handle: ScreenHandle)

/**
 * Turns a [ScreenDef] into views. THIS FILE IS THE LOOK OF EVERY SCREEN: the page chrome (toolbar, tabs, scrolling
 * content) and, per component, the one function below that draws it. To change how all toggles, or all headings, or all
 * pages look, change it here (or in the card views and tokens it uses) — no screen file or activity is involved.
 *
 * [routes] turns a nav row's `to` into an activity class name; a name with a '.' is taken as a class name already, and
 * anything else is looked up in [routes], then taken as a class in [hostPackage].
 */
class ScreenBuilder(
    private val context: Context,
    private val def: ScreenDef,
    private val routes: Map<String, String>,
    private val hostPackage: String,
) {
    private val handle = ScreenHandle()
    private val look = Look(context)

    fun build(): BuiltScreen {
        val toolbar = toolbar()
        val column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(color(R.color.screenBackground))
            addView(toolbar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, actionBarSize()))
        }
        val content = LinearLayout(context, null, 0, R.style.App_PageContent)
        val scroll = ScrollView(context, null, 0, R.style.App_PageScroll).apply {
            clipToPadding = false
            addView(content, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }

        // Every screen has the tab bar. Without tabs it is blank, but it keeps its height and look, so a screen with
        // no tabs still sits under the toolbar the same way as one that has them.
        val tabLayout = TabLayout(context).apply {
            tabMode = TabLayout.MODE_FIXED
            tabGravity = TabLayout.GRAVITY_FILL
            setSelectedTabIndicatorColor(color(R.color.app_text_label))
            setTabTextColors(color(R.color.app_text_body), color(R.color.app_text_label))
        }
        column.addView(tabLayout, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        handle.tabs.attach(tabLayout)

        // A `list` fills its tab with its own scrolling list, so it sits in the column beside the scroll area instead of inside it;
        // the scroll area is hidden while a list tab is shown.
        fun listPane(items: List<Node>): View? = items.singleOrNull()?.takeIf { it.type == "list" }?.let { ListPane.build(context, it, handle) }
        var scrollShown: (Int) -> Boolean = { true }
        if (def.tabs.isEmpty()) {
            val only = listPane(def.body)
            if (only != null) {
                column.addView(only, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
                scrollShown = { false }
            } else addNodes(content, def.body)
        } else {
            val lists = def.tabs.map { listPane(it.items) }
            val panes = def.tabs.mapIndexed { i, tab ->
                val list = lists[i]
                if (list != null) {
                    column.addView(list, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
                    list
                } else LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    addNodes(this, tab.items)
                    content.addView(this, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
                }
            }
            scrollShown = { position -> lists[position] == null }
            def.tabs.forEach { tabLayout.addTab(tabLayout.newTab().setText(it.label)) }
            tabLayout.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
                override fun onTabSelected(tab: TabLayout.Tab) {
                    panes.forEachIndexed { i, p -> p.visibility = if (i == tab.position) View.VISIBLE else View.GONE }
                    scroll.visibility = if (scrollShown(tab.position)) View.VISIBLE else View.GONE
                    scroll.smoothScrollTo(0, 0)
                    handle.tabs.picked(tab.position)
                }
                override fun onTabUnselected(tab: TabLayout.Tab) {}
                override fun onTabReselected(tab: TabLayout.Tab) {}
            })
            panes.forEachIndexed { i, p -> p.visibility = if (i == 0) View.VISIBLE else View.GONE }
        }
        scroll.visibility = if (scrollShown(0)) View.VISIBLE else View.GONE
        if (def.toolbar.isNotEmpty()) handle.toolbarMenu = ToolbarMenu(def.toolbar)
        // A style gives a programmatic view its text and orientation but not its layout size, so the scroll area's
        // share of the screen is set here (it was App.PageScroll's weight in the old layouts).
        column.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        ThemedChrome.page(column, scroll, toolbar, look, tabLayout)
        if (def.bar.isNotEmpty()) column.addView(bar(def.bar), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        return BuiltScreen(column, toolbar, handle)
    }

    // ── Page chrome ───────────────────────────────────────────────────────────

    private fun toolbar() = Toolbar(context).apply {
        setBackgroundColor(color(R.color.screenBackground))
        elevation = context.resources.getDimension(R.dimen.app_spacing_sm)
        setTitleTextColor(color(R.color.app_text_title))
        title = def.title
    }

    private fun actionBarSize(): Int {
        val tv = TypedValue()
        return if (context.theme.resolveAttribute(android.R.attr.actionBarSize, tv, true)) {
            TypedValue.complexToDimensionPixelSize(tv.data, context.resources.displayMetrics)
        } else context.resources.getDimensionPixelSize(R.dimen.app_actionbar_height)
    }

    private fun color(res: Int) = ContextCompat.getColor(context, res)

    // ── Components: one function each ─────────────────────────────────────────

    private fun addNodes(parent: LinearLayout, nodes: List<Node>) {
        var i = 0
        while (i < nodes.size) {
            val node = nodes[i]
            if (node.type == "stat") {
                // A run of stat items is one group, arranged by the theme.
                val run = nodes.drop(i).takeWhile { it.type == "stat" }
                val built = StatTiles.build(context, run.map { it.text("label") ?: "" })
                run.forEachIndexed { k, n -> handle.stats[n.id!!] = StatHandle(built.values[k]) }
                parent.addView(built.view)
                i += run.size
                continue
            }
            i++
            val view = when (node.type) {
                "section" -> section(node)
                "divider" -> divider()
                "nav" -> nav(node)
                "toggle" -> toggle(node)
                "dropdown" -> dropdown(node)
                "choice" -> choice(node)
                "slider" -> slider(node)
                "number" -> number(node)
                "duration" -> duration(node)
                "text" -> text(node)
                "pick" -> pick(node)
                "select" -> select(node)
                "scale" -> scale(node)
                "chips" -> chips(node)
                "multichoice" -> multichoice(node)
                "status" -> status(node)
                "color" -> colorCard(node)
                "menu" -> menu(node)
                "button" -> bodyButton(node)
                "value" -> value(node)
                "note" -> note(node)
                "custom" -> custom(node)
                "panel" -> panel(node)
                "list" -> error("a list is placed by the page, never inside another item")
                "calendar" -> calendar(node)
                else -> error("no renderer for '${node.type}' — every catalog component needs one in ScreenBuilder")
            }
            node.id?.let { handle.views[it] = view }
            node.text("showIf")?.let { ref ->
                handle.conditional += Triple(view, ref.removePrefix("!"), !ref.startsWith("!"))
            }
            parent.addView(view)
        }
    }

    private fun section(node: Node): View = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        val gap = context.resources.getDimensionPixelSize(R.dimen.app_card_gap)
        addView(TextView(context, null, 0, R.style.App_Text_Label).apply {
            text = node.text("title")
            setPadding(gap * 2, gap, gap * 2, 0)
        })
        addNodes(this, node.items)
    }

    private fun divider(): View = View(context).apply {
        setBackgroundColor(color(R.color.divider))
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, context.resources.getDimensionPixelSize(R.dimen.app_divider),
        ).apply { bottomMargin = context.resources.getDimensionPixelSize(R.dimen.app_card_gap) }
    }

    private fun note(node: Node): View {
        val gap = context.resources.getDimensionPixelSize(R.dimen.app_card_gap)
        return TextView(context, null, 0, R.style.App_Text_Hint).apply {
            text = node.text("text")
            setPadding(gap * 2, gap, gap * 2, gap)
        }
    }

    private fun nav(node: Node): View {
        val target = node.text("to")?.let { intentFor(it) }
        val card = renderNavCard(context, NavCardEntity(
            title = node.text("label") ?: "",
            subtitle = node.text("subtitle"),
            navigable = target != null || node.id != null,
            onNavigate = target?.let { intent -> { context.startActivity(intent) } },
        ))
        node.id?.let { handle.navs[it] = NavHandle(card) }
        return card
    }

    private fun toggle(node: Node): View {
        val card = renderSkeletonCard(context, SkeletonCardEntity(title = node.text("label") ?: "", info = node.text("help")))
        val h = ToggleHandle(card, handle)
        h.initialise()
        handle.toggles[node.id!!] = h
        return card
    }

    private fun dropdown(node: Node): View {
        val card = renderDropdownCard(context, DropdownCardEntity(title = node.text("label") ?: "", options = node.list("options")))
        handle.dropdowns[node.id!!] = DropdownHandle(card)
        return card
    }

    private fun choice(node: Node): View {
        val card = renderSkeletonCard(context, SkeletonCardEntity(title = node.text("label") ?: "", info = node.text("help")))
        val h = ChoiceHandle(card, node.list("options"), context, node.text("label") ?: "")
        h.initialise()
        handle.choices[node.id!!] = h
        return card
    }

    private fun slider(node: Node): View {
        val card = renderSkeletonCard(context, SkeletonCardEntity(title = node.text("label") ?: "", info = node.text("help")))
        val h = SliderHandle(card, node.text("min")!!.toFloat(), node.text("max")!!.toFloat(), node.text("step")!!.toFloat())
        h.initialise()
        handle.sliders[node.id!!] = h
        return card
    }

    private fun number(node: Node): View {
        val control = NumberControl(node.text("min")?.toInt() ?: 0, node.text("max")?.toInt() ?: 9999)
        handle.numbers[node.id!!] = NumberHandle(control)
        return fieldCard(node, SkeletonFullInput.Number(node.text("label") ?: "", node.text("unit"), control))
    }

    private fun duration(node: Node): View {
        val control = DurationControl()
        handle.durations[node.id!!] = DurationHandle(control)
        return fieldCard(node, SkeletonFullInput.Duration(node.text("label") ?: "", control))
    }

    private fun text(node: Node): View {
        val control = EntryControl()
        handle.texts[node.id!!] = TextHandle(control)
        return fieldCard(node, SkeletonFullInput.Entry(node.text("label") ?: "", control, numeric = node.text("keys") == "number"))
    }

    private fun pick(node: Node): View {
        val control = PickControl()
        handle.picks[node.id!!] = PickHandle(control)
        return fieldCard(node, SkeletonFullInput.Pick(node.text("label") ?: "", control))
    }

    private fun select(node: Node): View {
        val control = SelectControl(node.list("options"))
        handle.selects[node.id!!] = SelectHandle(control)
        return fieldCard(node, SkeletonFullInput.Select(node.text("label") ?: "", control))
    }

    private fun scale(node: Node): View {
        val control = ScaleControl(node.text("min")!!.toFloat(), node.text("max")!!.toFloat(), node.text("step")!!.toFloat())
        handle.scales[node.id!!] = ScaleHandle(control)
        return fieldCard(node, SkeletonFullInput.Scale(node.text("label") ?: "", control))
    }

    private fun chips(node: Node): View {
        val control = ChipsControl(node.list("options"))
        handle.chipsets[node.id!!] = ChipsHandle(control)
        return fieldCard(node, SkeletonFullInput.Chips(control))
    }

    /**
     * A card for one field, or, with `of`, the field goes into that toggle's or menu's card (a toggle's card closes it
     * while the switch is off) and nothing of its own is drawn here.
     */
    private fun fieldCard(node: Node, input: SkeletonFullInput): View {
        val owner = node.text("of")
        if (owner != null) {
            // The parser checked that this toggle or menu is written earlier.
            val toggle = handle.toggles[owner]
            if (toggle != null) toggle.hold(input) else handle.menus[owner]!!.hold(input)
            return View(context).apply { visibility = View.GONE }
        }
        return renderSkeletonCard(context, SkeletonCardEntity(title = node.text("label") ?: "", info = node.text("help"), fullInput = input))
    }

    private fun multichoice(node: Node): View {
        val card = renderSkeletonCard(context, SkeletonCardEntity(title = node.text("label") ?: "", info = node.text("help")))
        val h = MultiChoiceHandle(card, context)
        h.initialise()
        handle.multichoices[node.id!!] = h
        return card
    }

    private fun status(node: Node): View {
        val card = renderSkeletonCard(context, SkeletonCardEntity(title = node.text("label") ?: "", info = node.text("help")))
        handle.statuses[node.id!!] = StatusHandle(card)
        return card
    }

    private fun colorCard(node: Node): View {
        val card = renderSkeletonCard(context, SkeletonCardEntity(title = node.text("label") ?: "", info = node.text("help")))
        handle.colors[node.id!!] = ColorHandle(card)
        return card
    }

    private fun menu(node: Node): View {
        val entry = node.text("entry")
        val control = entry?.let { EntryControl() }
        val card = renderSkeletonCard(context, SkeletonCardEntity(
            title = node.text("label") ?: "",
            info = node.text("help"),
            fullInput = control?.let { SkeletonFullInput.Entry(entry, it) },
        ))
        handle.menus[node.id!!] = MenuHandle(card, control)
        return card
    }

    /** A button in the body: a full-width row. */
    private fun bodyButton(node: Node): View {
        val gap = context.resources.getDimensionPixelSize(R.dimen.app_card_gap)
        val button = MaterialButton(context, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply { text = node.text("label") }
        ThemedChrome.button(button, false, look)
        handle.buttons[node.id!!] = ButtonHandle(button)
        return FrameLayout(context).apply {
            setPadding(gap * 2, gap, gap * 2, gap)
            addView(button, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
    }

    /** The fixed bar under the scrolling content: the buttons share the width; the last one is the main action. */
    private fun bar(nodes: List<Node>): View {
        val gap = context.resources.getDimensionPixelSize(R.dimen.app_card_gap)
        return LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(if (look.p.page != 0) look.p.bar else color(R.color.screenBackground))
            elevation = context.resources.getDimension(R.dimen.app_spacing_sm)
            setPadding(gap * 2, gap, gap * 2, gap)
            nodes.forEachIndexed { i, node ->
                val last = i == nodes.lastIndex
                val button = if (last) MaterialButton(context) else MaterialButton(context, null, com.google.android.material.R.attr.materialButtonOutlinedStyle)
                button.text = node.text("label")
                ThemedChrome.button(button, last, look)
                handle.buttons[node.id!!] = ButtonHandle(button)
                addView(button, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { if (i > 0) marginStart = gap })
            }
        }
    }

    private fun value(node: Node): View {
        val card = renderValueCard(context, ValueCardEntity(label = node.text("label") ?: "", value = node.text("value") ?: "", description = node.text("note")))
        node.id?.let { handle.values[it] = ValueHandle(card) }
        return card
    }

    private fun panel(node: Node): View {
        val card = renderSkeletonCard(context, SkeletonCardEntity(title = node.text("label") ?: "", info = node.text("help")))
        val container = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val empty = TextView(context).apply {
            gravity = android.view.Gravity.CENTER
            look.size(this, R.dimen.app_text_stat_title)
            setTextColor(look.chart.hint)
            visibility = View.GONE
            val pad = context.resources.getDimensionPixelSize(R.dimen.app_card_padding_sm)
            setPadding(pad, pad, pad, pad)
        }
        val content = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(container, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(empty, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        card.host(content)
        val height = context.resources.getDimensionPixelSize(
            if (node.text("chart") == "tall") R.dimen.app_chart_height_tall else R.dimen.app_chart_height_standard)
        handle.panels[node.id!!] = PanelHandle(card, container, empty, height)
        return card
    }

    /** A `calendar` card: the month grid in a themed card. */
    private fun calendar(node: Node): View {
        val card = renderSkeletonCard(context, SkeletonCardEntity(title = node.text("label") ?: "", info = node.text("help")))
        val grid = CalendarGrid(context)
        card.host(grid)
        handle.calendars[node.id!!] = CalendarHandle(card, grid)
        return card
    }

    private fun custom(node: Node): View {
        val slot = FrameLayout(context)
        handle.slots[node.id!!] = SlotHandle(slot)
        return slot
    }

    private fun intentFor(to: String): Intent {
        val className = routes[to] ?: if ('.' in to) to else "$hostPackage.$to"
        return Intent().setClassName(context.packageName, className)
    }
}
