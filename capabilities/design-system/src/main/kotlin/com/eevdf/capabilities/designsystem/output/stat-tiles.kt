package com.eevdf.capabilities.designsystem.output

import android.content.Context
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.DimenRes
import androidx.core.content.ContextCompat
import com.eevdf.capabilities.designsystem.entities.Chrome
import com.eevdf.capabilities.designsystem.R
import com.google.android.material.card.MaterialCardView

/**
 * A group of figures (a `stat` run in a screen file), arranged the way the saved theme arranges them: two cards a row, one group of
 * rows (iOS grouped), or square tiles with a hairline gap (Carbon). [values] are the figure views, in order, for code to fill.
 */
internal object StatTiles {

    class Built(val view: View, val values: List<TextView>)

    fun build(context: Context, labels: List<String>): Built {
        val look = Look(context)
        return when (look.spec.chrome) {
            Chrome.ROWS -> rows(context, look, labels)
            Chrome.FLAT_TILE -> tiles(context, look, labels)
            else -> cards(context, look, labels)
        }
    }

    /**
     * A card in the saved look. Material 2 has no theme chrome, so it takes the app's own card style (App.Card: corner, stroke,
     * elevation, color, read from the same dimens and colors); every other look calls ThemedChrome.shape.
     */
    private fun newCard(context: Context, look: Look): MaterialCardView {
        val card = MaterialCardView(context)
        if (look.spec.chrome == Chrome.PLAIN) {
            val r = context.resources
            card.radius = r.getDimension(R.dimen.app_card_corner_radius)
            card.cardElevation = r.getDimension(R.dimen.app_card_elevation)
            card.strokeWidth = r.getDimensionPixelSize(R.dimen.app_card_stroke_width)
            card.strokeColor = ContextCompat.getColor(context, R.color.app_card_stroke)
            card.setCardBackgroundColor(ContextCompat.getColor(context, R.color.cardBackground))
        }
        // The theme's default card style (App.Card.Md) adds 16dp of content padding; the tile's body has its own padding, and the
        // sibling cards (App.Card) have none. Margins, not compat padding, set the gap, so nothing doubles up.
        card.setContentPadding(0, 0, 0, 0)
        card.useCompatPadding = false
        if (look.spec.chrome != Chrome.PLAIN) ThemedChrome.shape(card, look)
        return card
    }

    private fun figureColor(look: Look, i: Int): Int {
        if (look.spec.chrome == Chrome.PLAIN) {
            // Material 2 keeps the four colors the page always had.
            val res = intArrayOf(R.color.app_text_label, R.color.app_success_text, R.color.app_warning_text, R.color.app_stat_accent)[i % 4]
            return ContextCompat.getColor(look.context, res)
        }
        return when (i % 3) { 0 -> look.chart.cognitive; 1 -> look.chart.physical; else -> look.chart.emotional }
    }

    private fun label(look: Look, text: String, @DimenRes size: Int = R.dimen.app_text_stat_meta, color: Int = look.p.muted) = TextView(look.context).apply {
        this.text = text
        look.size(this, size)
        setTextColor(color)
    }

    private fun figure(look: Look, i: Int, @DimenRes size: Int, light: Boolean = false) = TextView(look.context).apply {
        text = "--"
        look.size(this, size)
        setTextColor(figureColor(look, i))
        typeface = if (light) Typeface.create("sans-serif-light", Typeface.NORMAL) else Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }

    /** Two cards a row. */
    private fun cards(context: Context, look: Look, labels: List<String>): Built {
        val gap = look.px(R.dimen.app_card_gap)
        val values = ArrayList<TextView>()
        val col = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; clipChildren = false; clipToPadding = false }
        labels.chunked(2).forEachIndexed { r, pair ->
            val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; clipChildren = false; clipToPadding = false }
            pair.forEachIndexed { k, text ->
                val i = r * 2 + k
                val card = newCard(context, look)
                val body = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
                val value = figure(look, i, R.dimen.app_text_stat_figure).apply { setPadding(0, look.px(R.dimen.app_spacing_cs), 0, 0) }
                val cap = label(look, text)
                if (look.spec.chrome == Chrome.HEADER_STRIP || look.spec.chrome == Chrome.DIVIDED_HEADER) {
                    // The caption is the card's header: a tinted strip (Bootstrap) or a line under it (Argon).
                    cap.setPadding(look.px(R.dimen.app_spacing_lg), look.px(R.dimen.app_spacing_md), look.px(R.dimen.app_spacing_lg), look.px(R.dimen.app_spacing_md))
                    if (look.spec.chrome == Chrome.HEADER_STRIP) { cap.setBackgroundColor(look.p.header); cap.setTextColor(look.p.text) }
                    body.addView(cap, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
                    body.addView(View(context).apply { setBackgroundColor(look.p.divider) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, look.px(R.dimen.app_hairline)))
                    value.setPadding(look.px(R.dimen.app_spacing_lg), look.px(R.dimen.app_spacing_md), look.px(R.dimen.app_spacing_lg), look.px(R.dimen.app_card_gap))
                } else {
                    body.setPadding(look.px(R.dimen.app_spacing_lg), look.px(R.dimen.app_card_gap), look.px(R.dimen.app_spacing_lg), look.px(R.dimen.app_card_gap))
                    body.addView(cap)
                }
                body.addView(value)
                card.addView(body)
                values += value
                row.addView(card, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (k == 0 && pair.size > 1) marginEnd = gap / 2
                    if (k == 1) marginStart = gap / 2
                })
            }
            col.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = gap })
        }
        return Built(col.also { it.setPadding(gap, gap, gap, 0) }, values)
    }

    /** One group of rows: the label on the left, the figure on the right, a hairline between. */
    private fun rows(context: Context, look: Look, labels: List<String>): Built {
        val gap = look.px(R.dimen.app_card_gap)
        val values = ArrayList<TextView>()
        val card = newCard(context, look)
        val body = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        labels.forEachIndexed { i, text ->
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(look.px(R.dimen.app_spacing_lg), look.px(R.dimen.app_spacing_lg), look.px(R.dimen.app_spacing_lg), look.px(R.dimen.app_spacing_lg))
            }
            if (i > 0) body.addView(View(context).apply { setBackgroundColor(look.p.divider) },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, look.px(R.dimen.app_hairline)).apply { marginStart = look.px(R.dimen.app_spacing_lg) })
            row.addView(TextView(context).apply { this.text = text; look.size(this, R.dimen.app_text_stat_row); setTextColor(look.p.text) },
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            val value = figure(look, i, R.dimen.app_text_stat_row)
            row.addView(value)
            values += value
            body.addView(row)
        }
        card.addView(body)
        val holder = LinearLayout(context).apply { setPadding(gap, gap, gap, gap); addView(card, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT) }
        return Built(holder, values)
    }

    /** Square tiles two a row, a hairline between them. */
    private fun tiles(context: Context, look: Look, labels: List<String>): Built {
        val gap = look.px(R.dimen.app_card_gap)
        val hair = look.px(R.dimen.app_stat_tile_gap_hair)
        val values = ArrayList<TextView>()
        val col = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; setPadding(gap, gap, gap, gap) }
        labels.chunked(2).forEachIndexed { r, pair ->
            val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            pair.forEachIndexed { k, text ->
                val i = r * 2 + k
                val tile = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    setBackgroundColor(look.p.fieldFill)
                    setPadding(look.px(R.dimen.app_spacing_lg), look.px(R.dimen.app_spacing_lg), look.px(R.dimen.app_spacing_lg), look.px(R.dimen.app_spacing_lg))
                }
                tile.addView(label(look, text, R.dimen.app_text_stat_heading))
                val value = figure(look, i, R.dimen.app_text_stat_figure_lg, light = true).apply { setPadding(0, look.px(R.dimen.app_stat_value_gap), 0, 0) }
                tile.addView(value)
                values += value
                row.addView(tile, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { if (k == 1) marginStart = hair })
            }
            col.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { if (r > 0) topMargin = hair })
        }
        return Built(col, values)
    }
}
