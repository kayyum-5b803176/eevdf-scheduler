package com.eevdf.capabilities.designsystem.output

import android.content.Context
import android.content.res.ColorStateList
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
import com.eevdf.capabilities.designsystem.entities.ButtonLayout
import com.eevdf.capabilities.designsystem.R
import com.eevdf.capabilities.designsystem.entities.Chrome
import com.eevdf.capabilities.designsystem.entities.MaterialVersion
import com.eevdf.capabilities.designsystem.entities.MetricLayout
import com.eevdf.capabilities.designsystem.entities.SliderLayout
import androidx.appcompat.widget.Toolbar
import com.google.android.material.button.MaterialButton
import com.google.android.material.slider.Slider
import com.google.android.material.tabs.TabLayout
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
        if (s.chrome == Chrome.PLAIN) return   // Material 2 changes nothing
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
                parts.body.addView(rule, 1, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, look.px(R.dimen.app_hairline)))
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

    /**
     * The page behind the cards and the toolbar, for the looks that have their own (Material 1: a grey page and a colored bar;
     * Material 3: a tinted page). Every other look has none and the app's own page stays.
     */
    fun page(column: View, scroll: View, toolbar: Toolbar, look: Look, tabs: TabLayout? = null) {
        val p = look.p
        if (p.page == 0) return
        column.setBackgroundColor(p.page)
        scroll.setBackgroundColor(p.page)
        toolbar.setBackgroundColor(p.bar)
        toolbar.setTitleTextColor(p.onBar)
        tabs?.apply {
            // The tab strip is part of the bar: same color, the bar's text (dimmed when not picked), an accent line under the pick.
            setBackgroundColor(p.bar)
            setTabTextColors((p.onBar and 0x00FFFFFF) or 0x99000000.toInt(), p.onBar)
            setSelectedTabIndicatorColor(if (look.spec.version == MaterialVersion.M1) p.onBar else p.accent)
        }
    }

    /** The toolbar's back arrow takes the bar's text color. Call after the action bar has set the arrow up. */
    fun tintNavigation(toolbar: Toolbar, look: Look) {
        if (look.p.page == 0) return
        toolbar.navigationIcon?.mutate()?.setTint(look.p.onBar)
    }

    /** A button of the bar or the body, drawn as the look wants it. [main] is the screen's main action. */
    fun button(b: MaterialButton, main: Boolean, look: Look) {
        val p = look.p
        when (look.spec.buttons) {
            ButtonLayout.OUTLINED -> Unit
            ButtonLayout.RAISED_FLAT -> {
                b.cornerRadius = look.px(R.dimen.app_spacing_cs)
                b.isAllCaps = true
                if (main) {
                    b.backgroundTintList = ColorStateList.valueOf(p.accent)
                    b.setTextColor(p.onAccent)
                    b.elevation = look.px(R.dimen.app_spacing_cs).toFloat()
                } else {
                    b.strokeWidth = 0
                    b.backgroundTintList = ColorStateList.valueOf(0)
                    b.setTextColor(p.accent)
                }
            }
            ButtonLayout.PILL -> {
                b.cornerRadius = look.px(R.dimen.app_button_pill_radius)
                if (main) {
                    b.backgroundTintList = ColorStateList.valueOf(p.accent)
                    b.setTextColor(p.onAccent)
                } else {
                    b.strokeColor = ColorStateList.valueOf(p.switchOff)
                    b.setTextColor(p.accent)
                }
            }
        }
    }

    /** A slider, drawn as the look wants it (a thin line, or a thick rounded bar). */
    fun slider(slider: Slider, look: Look) {
        val p = look.p
        val layout = look.spec.slider
        if (layout == SliderLayout.MATERIAL) return
        slider.thumbTintList = ColorStateList.valueOf(p.accent)
        slider.trackActiveTintList = ColorStateList.valueOf(p.accent)
        slider.trackInactiveTintList = ColorStateList.valueOf(p.addon)
        slider.haloTintList = ColorStateList.valueOf(p.accent and 0x00FFFFFF or 0x33000000)
        if (layout == SliderLayout.THIN) {
            slider.trackHeight = look.px(R.dimen.app_spacing_cs)
            slider.thumbRadius = look.px(R.dimen.app_slider_thumb_radius_sm)
        } else {
            slider.trackHeight = look.px(R.dimen.app_slider_track_height_lg)
            slider.thumbRadius = look.px(R.dimen.app_slider_thumb_radius)
        }
    }

    private fun styleMetric(metric: TextView, look: Look) {
        metric.typeface = Typeface.DEFAULT
        look.size(metric, R.dimen.app_text_size_sm)
        when (look.spec.metric) {
            MetricLayout.DOT_BADGE -> {
                metric.setTextColor(look.p.text)
                metric.compoundDrawablePadding = look.px(R.dimen.app_spacing_sm)
                metric.setCompoundDrawablesRelativeWithIntrinsicBounds(ThemedInputs.dot(look), null, null, null)
            }
            else -> metric.setTextColor(look.p.muted)
        }
    }

    /** A half-dp line along the top edge of a row. */
    private fun hairlineAbove(look: Look): Drawable {
        val line = GradientDrawable().apply { setColor(look.p.divider) }
        val thin = look.px(R.dimen.app_hairline_thin)
        return LayerDrawable(arrayOf<Drawable>(line)).apply {
            setLayerGravity(0, Gravity.TOP or Gravity.FILL_HORIZONTAL)
            setLayerHeight(0, thin)
        }
    }
}
