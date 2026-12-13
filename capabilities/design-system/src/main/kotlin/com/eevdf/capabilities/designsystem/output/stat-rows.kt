package com.eevdf.capabilities.designsystem.output

import android.content.Context
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import com.eevdf.capabilities.designsystem.entities.ChartColors
import com.eevdf.capabilities.designsystem.entities.Tone

/**
 * The rows a statistics card lists, drawn in the saved theme's colors: a label with a bar showing how much, a figure with a line of
 * detail under it, a small heading and an empty note. Code calls these to fill a `panel` and never names a color: it names a [Tone].
 */
public object StatRows {

    /** The colors for charts and rows in the saved theme (series, tones, heat levels, text). */
    public fun colors(context: Context): ChartColors = Look(context).chart

    /** A label and what it is worth on one line, with a bar of [percent] (0..100) in [color] under it. */
    public fun bar(context: Context, label: String, sublabel: String, percent: Int, color: Int, divider: Boolean): View {
        val look = Look(context)
        val c = look.chart
        val root = column(look)
        val line = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        line.addView(text(context, label, 13f, c.text, bold = true).apply { layoutParams = LinearLayout.LayoutParams(0, WRAP, 1f) })
        line.addView(text(context, sublabel, 11f, c.muted))
        root.addView(line)
        // The bar is a weighted pair: the filled part and the rest. No screen width is read, so it fits whatever the card's width is.
        val fill = percent.coerceIn(0, 100).coerceAtLeast(2)
        val track = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            weightSum = 100f
            setBackgroundColor(c.track)
            layoutParams = LinearLayout.LayoutParams(MATCH, look.dp(6)).apply { topMargin = look.dp(4) }
        }
        track.addView(View(context).apply { setBackgroundColor(color); layoutParams = LinearLayout.LayoutParams(0, MATCH, fill.toFloat()) })
        root.addView(track)
        if (divider) root.addView(rule(look))
        return root
    }

    /** A name and a figure on one line (the figure in the color of [tone]), with a line of detail under them and a hairline. */
    public fun stat(context: Context, primary: String, value: String, meta: String, tone: Tone): View {
        val look = Look(context)
        val c = look.chart
        val root = column(look)
        val top = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        top.addView(text(context, primary, 13f, c.text, bold = true).apply { layoutParams = LinearLayout.LayoutParams(0, WRAP, 1f) })
        top.addView(text(context, value, 13f, c.tone(tone), bold = true))
        root.addView(top)
        root.addView(text(context, meta, 11f, c.hint).apply {
            layoutParams = LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = look.dp(1) }
        })
        root.addView(rule(look))
        return root
    }

    /** A small bold heading between rows. */
    public fun heading(context: Context, label: String): TextView {
        val look = Look(context)
        return text(context, label, 12f, look.chart.muted, bold = true).apply {
            layoutParams = LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = look.dp(6); bottomMargin = look.dp(4) }
        }
    }

    /** A centered note for a card with nothing to list. */
    public fun empty(context: Context, message: String): TextView {
        val look = Look(context)
        return text(context, message, 12f, look.chart.hint).apply {
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = look.dp(4); bottomMargin = look.dp(4) }
        }
    }

    private const val MATCH = LinearLayout.LayoutParams.MATCH_PARENT
    private const val WRAP = LinearLayout.LayoutParams.WRAP_CONTENT

    private fun column(look: Look) = LinearLayout(look.context).apply {
        orientation = LinearLayout.VERTICAL
        layoutParams = LinearLayout.LayoutParams(MATCH, WRAP).apply { bottomMargin = look.dp(10) }
    }

    private fun rule(look: Look): View = View(look.context).apply {
        setBackgroundColor(look.chart.rule)
        layoutParams = LinearLayout.LayoutParams(MATCH, look.dp(1)).apply { topMargin = look.dp(6) }
    }

    private fun text(context: Context, value: String, size: Float, color: Int, bold: Boolean = false) = TextView(context).apply {
        text = value
        textSize = size
        setTextColor(color)
        if (bold) setTypeface(null, Typeface.BOLD)
    }
}
