package com.eevdf.capabilities.designsystem.output

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import com.eevdf.capabilities.designsystem.entities.CardTheme
import com.eevdf.capabilities.designsystem.entities.Chrome
import com.eevdf.capabilities.designsystem.entities.MetricLayout
import com.google.android.material.card.MaterialCardView
import kotlin.math.roundToInt

/** The parts of a skeleton card the theme restyles. */
internal class CardParts(
    val card: MaterialCardView,
    val body: LinearLayout,
    val titleRow: LinearLayout,
    val title: TextView,
    val subtitle: TextView,
    val metric: TextView,
    val full: View,
    val small: View,
)

/**
 * Restyles a card for the chosen theme: its shape (corner, border, shadow, surface) and, for the skeleton card, how its rows are
 * built (a tinted header strip, a hairline under the title, or one group of rows). The Material theme changes nothing.
 */
internal object ThemedChrome {

    /** The card shape for any card view. Every card view calls this once, after its own density settings. */
    fun shape(card: MaterialCardView, context: Context) = shape(card, Look(context))

    fun shape(card: MaterialCardView, look: Look) {
        val s = look.spec
        if (s.theme == CardTheme.MATERIAL) return
        card.radius = look.dp(s.cornerDp ?: 12).toFloat()
        card.strokeWidth = look.dp(s.strokeDp)
        card.strokeColor = look.p.divider
        card.cardElevation = look.dp(s.elevationDp).toFloat()
        card.setCardBackgroundColor(look.p.surface)
    }

    fun apply(parts: CardParts, look: Look) {
        val s = look.spec
        val p = look.p
        if (s.chrome == Chrome.PLAIN) return
        shape(parts.card, look)
        parts.title.setTextColor(p.text)
        parts.subtitle.setTextColor(p.muted)
        styleMetric(parts.metric, look)
        if (s.chrome == Chrome.FLAT_TILE) parts.title.typeface = Typeface.create(parts.title.typeface, Typeface.NORMAL)

        val padH = parts.body.paddingLeft
        val padV = parts.body.paddingTop
        val slots = listOf(parts.subtitle, parts.metric, parts.full, parts.small)
        when (s.chrome) {
            Chrome.HEADER_STRIP, Chrome.DIVIDED_HEADER -> {
                // The title row runs edge to edge (a strip, or a hairline under it); everything else keeps the card's inset.
                parts.body.setPadding(0, 0, 0, padV)
                parts.titleRow.setPadding(padH, padV, padH, padV)
                if (s.chrome == Chrome.HEADER_STRIP) parts.titleRow.setBackgroundColor(p.header)
                for (v in slots) v.setPadding(padH, v.paddingTop, padH, v.paddingBottom)
                val rule = View(parts.body.context).apply { setBackgroundColor(p.divider) }
                parts.body.addView(rule, 1, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, look.dp(1)))
            }
            Chrome.ROWS -> {
                // One group: every row has the same inset and a hairline above it (a hidden row draws no line).
                val rowPad = look.dp(s.rowPadDp)
                parts.body.setPadding(padH, 0, padH, 0)
                parts.titleRow.setPadding(0, rowPad, 0, rowPad)
                for (v in slots) {
                    (v.layoutParams as? ViewGroup.MarginLayoutParams)?.topMargin = 0
                    v.setPadding(0, rowPad, 0, rowPad)
                    v.background = hairlineAbove(look)
                }
            }
            else -> Unit
        }
    }

    private fun styleMetric(metric: TextView, look: Look) {
        metric.typeface = Typeface.DEFAULT
        metric.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        when (look.spec.metric) {
            MetricLayout.DOT_BADGE -> {
                metric.setTextColor(look.p.text)
                metric.compoundDrawablePadding = look.dp(6)
                metric.setCompoundDrawablesRelativeWithIntrinsicBounds(ThemedInputs.dot(look), null, null, null)
            }
            else -> metric.setTextColor(look.p.muted)
        }
    }

    /** A half-dp line along the top edge of a row. */
    private fun hairlineAbove(look: Look): Drawable {
        val line = GradientDrawable().apply { setColor(look.p.divider) }
        val thin = (look.context.resources.displayMetrics.density * 0.5f).roundToInt().coerceAtLeast(1)
        return LayerDrawable(arrayOf<Drawable>(line)).apply {
            setLayerGravity(0, Gravity.TOP or Gravity.FILL_HORIZONTAL)
            setLayerHeight(0, thin)
        }
    }
}
