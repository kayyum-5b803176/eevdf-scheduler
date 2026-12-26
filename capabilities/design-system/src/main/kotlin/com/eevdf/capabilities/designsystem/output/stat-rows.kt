package com.eevdf.capabilities.designsystem.output

import android.content.Context
import android.graphics.Typeface
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import com.eevdf.capabilities.designsystem.R
import com.eevdf.capabilities.designsystem.entities.ChartColors
import com.eevdf.capabilities.designsystem.entities.Tone

/** The text sizes a chart uses (axis ticks, labels, values). Each is a dimen in dimens.xml; code names one and never a number. */
public enum class ChartText(internal val dimen: Int) {
    TICK(R.dimen.app_chart_text_tick),
    SMALL(R.dimen.app_chart_text_small),
    AXIS(R.dimen.app_chart_text_axis),
    LABEL(R.dimen.app_chart_text_label),
    VALUE(R.dimen.app_chart_text_value),
}

/**
 * The rows a statistics card lists, drawn in the saved theme's colors: a label with a bar showing how much, a figure with a line of
 * detail under it, a small heading and an empty note. Code calls these to fill a `panel` and never names a color or a size: it
 * names a [Tone], and every size is a dimen.
 */
public object StatRows {

    /** The colors for charts and rows in the saved theme (series, tones, heat levels, text). */
    public fun colors(context: Context): ChartColors = Look(context).chart

    /** A chart's text size, in the dp a chart library takes. */
    public fun chartText(context: Context, size: ChartText): Float =
        context.resources.getDimension(size.dimen) / context.resources.displayMetrics.density

    /** A label and what it is worth on one line, with a bar of [percent] (0..100) in [color] under it. With [onOpen] the row opens on a tap. */
    public fun bar(context: Context, label: String, sublabel: String, percent: Int, color: Int, divider: Boolean, onOpen: (() -> Unit)? = null): View {
        val look = Look(context)
        val c = look.chart
        val root = column(look)
        val line = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        line.addView(text(look, nameOf(label, onOpen), R.dimen.app_text_stat_title, c.text, bold = true).apply { layoutParams = LinearLayout.LayoutParams(0, WRAP, 1f) })
        line.addView(text(look, sublabel, R.dimen.app_text_stat_meta, c.muted))
        root.addView(line)
        // The bar is a weighted pair: the filled part and the rest. No screen width is read, so it fits whatever the card's width is.
        val fill = percent.coerceIn(0, 100).coerceAtLeast(2)
        val track = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            weightSum = 100f
            setBackgroundColor(c.track)
            layoutParams = LinearLayout.LayoutParams(MATCH, look.px(R.dimen.app_stat_bar_height)).apply { topMargin = look.px(R.dimen.app_spacing_sm) }
        }
        track.addView(View(context).apply { setBackgroundColor(color); layoutParams = LinearLayout.LayoutParams(0, MATCH, fill.toFloat()) })
        root.addView(track)
        if (divider) root.addView(rule(look))
        opens(root, onOpen)
        return root
    }

    /** A name and a figure on one line (the figure in the color of [tone]), with a line of detail under them and a hairline. With [onOpen] the row opens on a tap. */
    public fun stat(context: Context, primary: String, value: String, meta: String, tone: Tone, onOpen: (() -> Unit)? = null): View {
        val look = Look(context)
        val c = look.chart
        val root = column(look)
        val top = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        top.addView(text(look, nameOf(primary, onOpen), R.dimen.app_text_stat_title, c.text, bold = true).apply { layoutParams = LinearLayout.LayoutParams(0, WRAP, 1f) })
        top.addView(text(look, value, R.dimen.app_text_stat_title, c.tone(tone), bold = true))
        root.addView(top)
        root.addView(text(look, meta, R.dimen.app_text_stat_meta, c.hint).apply {
            layoutParams = LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = look.px(R.dimen.app_hairline) }
        })
        root.addView(rule(look))
        opens(root, onOpen)
        return root
    }

    private fun nameOf(label: String, onOpen: (() -> Unit)?): String = if (onOpen == null) label else "$label  ›"

    /** The whole row, from line to line, is the button. */
    private fun opens(row: View, onOpen: (() -> Unit)?) {
        if (onOpen == null) return
        val ripple = TypedValue()
        if (row.context.theme.resolveAttribute(android.R.attr.selectableItemBackground, ripple, true)) row.setBackgroundResource(ripple.resourceId)
        row.setOnClickListener { onOpen() }
    }

    /** A small bold heading between rows. */
    public fun heading(context: Context, label: String): TextView {
        val look = Look(context)
        return text(look, label, R.dimen.app_text_stat_heading, look.chart.muted, bold = true).apply {
            layoutParams = LinearLayout.LayoutParams(MATCH, WRAP).apply {
                topMargin = look.px(R.dimen.app_spacing_sm); bottomMargin = look.px(R.dimen.app_spacing_sm)
            }
        }
    }

    /** A centered note for a card with nothing to list. */
    public fun empty(context: Context, message: String): TextView {
        val look = Look(context)
        return text(look, message, R.dimen.app_text_stat_heading, look.chart.hint).apply {
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(MATCH, WRAP).apply {
                topMargin = look.px(R.dimen.app_spacing_sm); bottomMargin = look.px(R.dimen.app_spacing_sm)
            }
        }
    }

    /** A day's task in the calendar's detail card: a colored dot, the task name and its total, in the task's [color]. */
    public fun session(context: Context, name: String, total: String, color: Int): View {
        val look = Look(context)
        val c = look.chart
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(MATCH, WRAP).apply { bottomMargin = look.px(R.dimen.app_spacing_sm) }
        }
        val dot = look.px(R.dimen.app_calendar_dot_summary)
        row.addView(CalendarGrid.dot(context, color), LinearLayout.LayoutParams(dot, dot).apply { marginEnd = look.px(R.dimen.app_spacing_md) })
        row.addView(text(look, name, R.dimen.app_text_stat_title, c.text, bold = true).apply { layoutParams = LinearLayout.LayoutParams(0, WRAP, 1f) })
        row.addView(text(look, total, R.dimen.app_text_stat_title, color, bold = true))
        return row
    }

    /** The indented lines under a [session]: one text line for each run, in the muted color. */
    public fun runLines(context: Context, lines: List<String>): View {
        val look = Look(context)
        val col = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(MATCH, WRAP).apply {
                marginStart = look.px(R.dimen.app_calendar_indent); bottomMargin = look.px(R.dimen.app_spacing_md)
            }
        }
        lines.forEach { line ->
            col.addView(text(look, line, R.dimen.app_text_stat_meta, look.chart.muted).apply {
                layoutParams = LinearLayout.LayoutParams(WRAP, WRAP).apply { bottomMargin = look.px(R.dimen.app_spacing_cs) }
            })
        }
        return col
    }

    private const val MATCH = LinearLayout.LayoutParams.MATCH_PARENT
    private const val WRAP = LinearLayout.LayoutParams.WRAP_CONTENT

    private fun column(look: Look) = LinearLayout(look.context).apply {
        orientation = LinearLayout.VERTICAL
        layoutParams = LinearLayout.LayoutParams(MATCH, WRAP).apply { bottomMargin = look.px(R.dimen.app_card_gap) }
    }

    private fun rule(look: Look): View = View(look.context).apply {
        setBackgroundColor(look.chart.rule)
        layoutParams = LinearLayout.LayoutParams(MATCH, look.px(R.dimen.app_hairline)).apply { topMargin = look.px(R.dimen.app_spacing_sm) }
    }

    private fun text(look: Look, value: String, @androidx.annotation.DimenRes size: Int, color: Int, bold: Boolean = false) = TextView(look.context).apply {
        text = value
        look.size(this, size)
        setTextColor(color)
        if (bold) setTypeface(null, Typeface.BOLD)
    }
}
