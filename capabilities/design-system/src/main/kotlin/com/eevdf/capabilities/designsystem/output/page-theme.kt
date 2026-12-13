package com.eevdf.capabilities.designsystem.output

import android.content.res.ColorStateList
import android.graphics.Color
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.widget.Toolbar
import androidx.core.widget.NestedScrollView
import com.eevdf.capabilities.designsystem.entities.ButtonLayout
import com.eevdf.capabilities.designsystem.entities.CardTheme
import com.eevdf.capabilities.designsystem.entities.Chrome
import com.eevdf.capabilities.designsystem.entities.MaterialVersion
import com.eevdf.capabilities.designsystem.entities.TextFieldLayout
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.android.material.tabs.TabLayout
import com.google.android.material.textfield.TextInputLayout
import java.util.Locale

/**
 * Gives a screen that is still a hand-written layout (the statistics tabs, for now) the saved theme. A screen file gets its theme
 * from the builder; a layout gets it from here: call [activity] once for the toolbar, the tabs and the page, and [content] once on
 * each inflated page. Nothing is changed for Material 2, which is what these layouts already draw.
 *
 * What [content] restyles: every card (corner, border, shadow, surface), the small all-caps title at the top of a card (its case,
 * color, and, for the header looks, a strip or a hairline under it), text fields, and the Apply button. Anything else (chart lines,
 * the colored values) keeps its own colors.
 */
public object PageTheme {

    /** The toolbar, the tab strip and the page behind them, for the looks that have their own page (Material 1 and 3). */
    public fun activity(root: View, toolbar: Toolbar, tabs: TabLayout?) {
        val look = Look(root.context)
        val p = look.p
        if (p.page == 0) return
        root.setBackgroundColor(p.page)
        toolbar.setBackgroundColor(p.bar)
        toolbar.setTitleTextColor(p.onBar)
        toolbar.navigationIcon?.mutate()?.setTint(p.onBar)
        tabs?.apply {
            setBackgroundColor(p.bar)
            setTabTextColors((p.onBar and 0x00FFFFFF) or 0x99000000.toInt(), p.onBar)
            setSelectedTabIndicatorColor(if (look.spec.version == MaterialVersion.M3) p.accent else p.onBar)
        }
    }

    /** One inflated page: its cards, card titles, fields and Apply button. */
    public fun content(view: View) {
        val look = Look(view.context)
        if (look.spec.chrome == Chrome.PLAIN) return   // Material 2: the layout already is the look
        walk(view, look)
    }

    private fun walk(v: View, look: Look) {
        if (look.p.page != 0 && (v is NestedScrollView || v is ScrollView)) v.setBackgroundColor(look.p.page)
        when (v) {
            is MaterialCardView -> card(v, look)
            is TextInputLayout -> field(v, look)
            is MaterialButton -> if (v.text.toString() == "Apply") button(v, look)
        }
        if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i), look)
    }

    // ── cards ──────────────────────────────────────────────────────────────────────────────────────

    private fun card(card: MaterialCardView, look: Look) {
        ThemedChrome.shape(card, look)
        val body = card.getChildAt(0) as? LinearLayout ?: return
        val caption = body.getChildAt(0) as? TextView ?: return
        val text = caption.text.toString()
        if (text.length < 4 || text != text.uppercase(Locale.ROOT)) return   // not a card title
        val s = look.spec
        val p = look.p
        val sentence = s.chrome == Chrome.TONAL_CARD || s.chrome == Chrome.HEADER_STRIP || s.chrome == Chrome.FLAT_TILE
        if (sentence) caption.text = text.lowercase(Locale.ROOT).replaceFirstChar { it.titlecase(Locale.ROOT) }
        caption.setTextColor(if (s.chrome == Chrome.HEADER_STRIP) p.text else p.muted)

        if (s.chrome == Chrome.HEADER_STRIP || s.chrome == Chrome.DIVIDED_HEADER) {
            // The title runs edge to edge (a tinted strip, or a hairline under it); the rest keeps the card's inset.
            val padH = body.paddingLeft
            val padV = body.paddingTop
            body.setPadding(0, 0, 0, padV)
            caption.setPadding(padH, padV, padH, padV)
            (caption.layoutParams as? LinearLayout.LayoutParams)?.apply {
                width = ViewGroup.LayoutParams.MATCH_PARENT
                bottomMargin = look.dp(8)
            }
            if (s.chrome == Chrome.HEADER_STRIP) caption.setBackgroundColor(p.header)
            for (i in 1 until body.childCount) {
                val c = body.getChildAt(i)
                c.setPadding(c.paddingLeft + padH, c.paddingTop, c.paddingRight + padH, c.paddingBottom)
            }
            val rule = View(card.context).apply { setBackgroundColor(p.divider) }
            body.addView(rule, 1, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, look.dp(1)))
        }
    }

    // ── fields and buttons ─────────────────────────────────────────────────────────────────────────

    private fun field(til: TextInputLayout, look: Look) {
        val s = look.spec
        val p = look.p
        val corner = look.dp(s.cornerDp ?: 4).toFloat()
        when (s.text) {
            TextFieldLayout.UNDERLINE_ACCENT -> {
                til.boxBackgroundMode = TextInputLayout.BOX_BACKGROUND_FILLED
                til.setBoxBackgroundColor(Color.TRANSPARENT)
                til.setBoxCornerRadii(0f, 0f, 0f, 0f)
            }
            TextFieldLayout.TONAL_BOX, TextFieldLayout.LABEL_ABOVE_FILLED -> {
                til.boxBackgroundMode = TextInputLayout.BOX_BACKGROUND_FILLED
                til.setBoxBackgroundColor(p.fieldFill)
                val top = if (s.text == TextFieldLayout.TONAL_BOX) corner else 0f
                til.setBoxCornerRadii(top, top, 0f, 0f)
            }
            else -> til.setBoxCornerRadii(corner, corner, corner, corner)
        }
        val focused = intArrayOf(android.R.attr.state_focused)
        til.setBoxStrokeColorStateList(ColorStateList(arrayOf(focused, intArrayOf()), intArrayOf(p.accent, p.fieldLine)))
        til.hintTextColor = ColorStateList.valueOf(p.accent)
        til.defaultHintTextColor = ColorStateList.valueOf(p.muted)
    }

    private fun button(b: MaterialButton, look: Look) {
        val s = look.spec
        val p = look.p
        if (s.buttons != ButtonLayout.OUTLINED) {
            ThemedChrome.button(b, true, look)   // Material 1 and 3 have their own buttons
            return
        }
        if (s.theme == CardTheme.MATERIAL) return
        b.backgroundTintList = ColorStateList.valueOf(p.accent)
        b.setTextColor(p.onAccent)
        b.strokeWidth = 0
        b.cornerRadius = look.dp(s.cornerDp ?: 4)
    }
}
