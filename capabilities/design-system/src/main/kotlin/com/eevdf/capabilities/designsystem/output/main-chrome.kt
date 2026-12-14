package com.eevdf.capabilities.designsystem.output

import android.content.res.ColorStateList
import android.view.Menu
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.appcompat.widget.Toolbar
import androidx.core.content.ContextCompat
import com.eevdf.capabilities.designsystem.R
import com.eevdf.capabilities.designsystem.entities.MaterialVersion
import com.google.android.material.tabs.TabLayout

/** The parts of the main screen that take the look's page and bar colors. */
class MainChromeViews(
    val root: View,
    val toolbar: Toolbar,
    val tabs: TabLayout,
    val statsBar: View,
    val stats: TextView,
    val fairness: TextView,
    val rank: TextView,
)

/**
 * The main screen's page, toolbar, tab strip, stats bar and toolbar icons in the look's colors, as the settings screens already have
 * them (ThemedChrome.page): Material 1 a grey page and a teal bar, Material 3 a tinted page, Bootstrap, Argon and Carbon their own.
 * Material 2 has none and gets the app's own colors back, so a look picked in Settings shows when the person returns; this
 * both sets and restores. Called every time the screen comes to the front, and again once the menu has been inflated.
 */
object MainChrome {

    fun apply(v: MainChromeViews) {
        val context = v.root.context
        val look = Look(context)
        val p = look.p
        val themed = p.page != 0
        fun app(res: Int) = ContextCompat.getColor(context, res)
        val custom = ThemeColors.hasBar(context)
        val page = ThemeColors.page(context, if (themed) p.page else app(R.color.screenBackground))
        val bar = ThemeColors.bar(context, if (themed) p.bar else app(R.color.headerBackground))
        val onBar = ThemeColors.onBar(context, if (themed) p.onBar else app(android.R.color.white), bar)
        val soft = themed || custom   // the bar's own text colour, dimmed, rather than the app's fixed whites
        fun alpha(a: Int) = (onBar and 0x00FFFFFF) or (a shl 24)

        v.root.setBackgroundColor(page)
        v.toolbar.setBackgroundColor(bar)
        v.toolbar.setTitleTextColor(onBar)
        v.toolbar.navigationIcon?.mutate()?.setTint(onBar)
        v.toolbar.overflowIcon?.mutate()?.setTint(onBar)
        v.tabs.setBackgroundColor(bar)
        v.tabs.setTabTextColors(if (soft) alpha(TAB_DIM) else app(R.color.app_white_67), onBar)
        v.tabs.setSelectedTabIndicatorColor(if (themed && look.spec.version != MaterialVersion.M1) p.accent else onBar)
        v.statsBar.setBackgroundColor(if (themed || custom) bar else app(R.color.statsBarBackground))
        v.stats.setTextColor(if (soft) alpha(STATS_STRONG) else app(R.color.app_white_80))
        v.fairness.setTextColor(if (soft) alpha(STATS_SOFT) else app(R.color.app_white_67))
        v.rank.setTextColor(onBar)
        tintMenu(v.toolbar)
    }

    /** The toolbar's menu icons, and the icons inside its custom action views, take the bar's text color. Call after the menu is inflated. */
    fun tintMenu(toolbar: Toolbar) {
        val context = toolbar.context
        val look = Look(context)
        val ownBar = if (look.p.page != 0) look.p.bar else ContextCompat.getColor(context, R.color.headerBackground)
        val onBar = ThemeColors.onBar(context, if (look.p.page != 0) look.p.onBar else ContextCompat.getColor(context, android.R.color.white), ThemeColors.bar(context, ownBar))
        val menu: Menu = toolbar.menu
        for (i in 0 until menu.size()) {
            val item = menu.getItem(i)
            item.icon?.mutate()?.setTint(onBar)
            item.actionView?.let { tintImages(it, onBar) }
        }
        toolbar.overflowIcon?.mutate()?.setTint(onBar)
    }

    private fun tintImages(view: View, color: Int) {
        if (view is ImageView) view.imageTintList = ColorStateList.valueOf(color)
        if (view is ViewGroup) for (i in 0 until view.childCount) tintImages(view.getChildAt(i), color)
    }

    // How much of the bar's text color the dimmed texts keep (as the app's own white 67% and 80%).
    private const val TAB_DIM = 0x99
    private const val STATS_STRONG = 0xCC
    private const val STATS_SOFT = 0xAA
}
