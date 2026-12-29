package com.eevdf.capabilities.designsystem.screens

import android.view.Menu
import android.view.MenuItem
import android.widget.Toast
import androidx.appcompat.widget.Toolbar
import androidx.core.content.ContextCompat
import com.eevdf.capabilities.designsystem.R
import com.eevdf.capabilities.designsystem.output.BadgeActionView
import com.eevdf.capabilities.designsystem.output.Look
import com.eevdf.capabilities.designsystem.output.ThemeColors

/** A toolbar `action`: what a tap does (or a hold, for the kind `hold`), and the count shown on its badge (zero hides the badge). */
class ToolbarActionHandle internal constructor() {
    private var run: (() -> Unit)? = null
    private var view: BadgeActionView? = null

    /** The number on the badge, for example how many filters are chosen; zero hides it. */
    var count: Int = 0
        set(value) { field = value; view?.setCount(value) }

    /** True draws the icon red: something is off that should not be forgotten. */
    var alert: Boolean = false
        set(value) { field = value; view?.let(::color) }

    fun onClick(action: () -> Unit) { run = action }

    /** [holdHint]: the action runs when the button is held for three seconds, and a shorter press only says this. Null: a tap runs it. */
    internal fun attach(v: BadgeActionView, holdHint: String?) {
        view = v
        v.setCount(count)
        color(v)
        if (holdHint == null) v.setOnClickListener { run?.invoke() }
        else {
            v.setOnClickListener { Toast.makeText(v.context, holdHint, Toast.LENGTH_SHORT).show() }
            v.setOnHeld { run?.invoke() }
        }
    }

    private fun color(v: BadgeActionView) { if (alert) v.setIconColor(ContextCompat.getColor(v.context, R.color.app_color_error)) }
}

/** A toolbar overflow `item`: what choosing it does. */
class MenuItemHandle internal constructor() {
    internal var run: (() -> Unit)? = null
    fun onClick(action: () -> Unit) { run = action }
}

/**
 * Puts a screen file's `toolbar` into the action bar's menu: each `action` as a button with a count badge, each `item` under the
 * overflow icon. Icons and badge take the bar's text color from the look (or the picked bar color), so no screen sets one.
 */
internal class ToolbarMenu(private val entries: List<ToolbarEntry>) {
    val actions: Map<String, ToolbarActionHandle> = entries.filter { it.type == "action" }.associate { it.id to ToolbarActionHandle() }
    val items: Map<String, MenuItemHandle> = entries.filter { it.type == "item" }.associate { it.id to MenuItemHandle() }

    fun fill(menu: Menu, toolbar: Toolbar) {
        val context = toolbar.context
        val look = Look(context)
        // The same decision as the bar itself: a look (or a picked color) with its own bar uses its colors, a plain look keeps the light bar.
        val themed = look.p.page != 0 || ThemeColors.hasBar(context)
        val bar = if (themed) ThemeColors.bar(context, look.p.bar) else ContextCompat.getColor(context, R.color.screenBackground)
        val ink = if (themed) ThemeColors.onBar(context, look.p.onBar, bar) else ContextCompat.getColor(context, R.color.app_text_title)
        menu.clear()
        entries.forEachIndexed { i, entry ->
            val item = menu.add(Menu.NONE, BASE_ID + i, i, entry.label)
            if (entry.type == "action") {
                item.setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS)
                val view = BadgeActionView(context, ink, bar, if (entry.iconRes != 0) entry.iconRes else iconOf(entry.icon), entry.label)
                item.actionView = view
                actions[entry.id]?.attach(view, holdHint = entry.label.takeIf { entry.kind == "hold" })
            } else {
                item.setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER)
            }
        }
        // The overflow button is made after the menu is handed to the bar, so it is tinted once that has happened.
        toolbar.post { toolbar.overflowIcon?.mutate()?.setTint(ink) }
    }

    /** True when [menuId] was one of this screen's overflow items and its action ran. */
    fun select(menuId: Int): Boolean {
        val entry = entries.getOrNull(menuId - BASE_ID)?.takeIf { it.type == "item" } ?: return false
        items[entry.id]?.run?.invoke()
        return true
    }

    /** The drawable of an action's `icon`: the filter funnel unless the screen file names another icon the engine knows. */
    private fun iconOf(icon: String?): Int = when (icon) {
        "layers" -> R.drawable.outline_layers_24
        "sort" -> R.drawable.ic_sort_24
        "power" -> R.drawable.outline_power_24
        else -> R.drawable.ic_filter_24
    }

    private companion object { const val BASE_ID = 0x7e000000 }
}
