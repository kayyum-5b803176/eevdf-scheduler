package com.eevdf.capabilities.designsystem.output

import android.content.Context
import android.view.View
import androidx.appcompat.widget.Toolbar
import androidx.core.content.ContextCompat
import com.eevdf.capabilities.designsystem.R

/** The colors a plain list screen draws with, from the look (or the app's own colors where the look has none). */
class ScreenColors(
    val page: Int, val bar: Int, val onBar: Int,
    val row: Int, val divider: Int,
    val title: Int, val body: Int, val hint: Int, val accent: Int,
)

/**
 * A plain screen (a toolbar over a list, such as the event log) in the look's colors: the page, the toolbar and its title and icons, and
 * the colors its rows read from [colors]. Material 2 has none of its own, so it gets the app's own colors back; this both sets and
 * restores, and is called every time the screen comes to the front.
 */
object ScreenChrome {

    fun colors(context: Context): ScreenColors {
        val look = Look(context)
        val p = look.p
        fun app(res: Int) = ContextCompat.getColor(context, res)
        val own = if (p.page != 0) {
            ScreenColors(p.page, p.bar, p.onBar, p.surface, p.divider, p.text, p.text, p.muted, p.accent)
        } else {
            ScreenColors(
                app(R.color.screenBackground), app(R.color.app_text_label), app(android.R.color.white),
                app(R.color.app_white), app(R.color.divider),
                app(R.color.app_text_title), app(R.color.app_text_body), app(R.color.app_text_hint), app(R.color.app_text_label),
            )
        }
        // The colours the person picked (Display > Render > Color) take the look's.
        val bar = ThemeColors.bar(context, own.bar)
        return ScreenColors(
            ThemeColors.page(context, own.page), bar, ThemeColors.onBar(context, own.onBar, bar),
            own.row, own.divider, own.title, own.body, own.hint, ThemeColors.accent(context, own.accent),
        )
    }

    /** Colors the page behind [root], the [toolbar] and its title, back arrow and menu icons. Call again after the menu is inflated. */
    fun apply(root: View, toolbar: Toolbar) {
        val c = colors(root.context)
        root.setBackgroundColor(c.page)
        toolbar.setBackgroundColor(c.bar)
        toolbar.setTitleTextColor(c.onBar)
        toolbar.navigationIcon?.mutate()?.setTint(c.onBar)
        MainChrome.tintMenu(toolbar)
    }
}
