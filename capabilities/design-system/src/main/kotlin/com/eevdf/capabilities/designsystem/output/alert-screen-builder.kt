package com.eevdf.capabilities.designsystem.output

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.ColorRes
import androidx.annotation.DimenRes
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import com.eevdf.capabilities.designsystem.R
import com.eevdf.capabilities.designsystem.entities.Chrome
import com.eevdf.capabilities.designsystem.screens.CardDef
import com.eevdf.capabilities.designsystem.screens.CardNode
import com.google.android.material.button.MaterialButton

/**
 * Builds a full-screen alert (the expired-timer alarm over the lock screen, the wake alert) from its card file
 * (assets/cards/alarm-screen.card.yaml, wake-screen.card.yaml): a red screen with a centred column of text and big buttons. The file
 * says which parts there are; this says how each is drawn, from dimens.xml and colors.xml. Both screens used to carry their own
 * typed-in sizes and colours (an XML layout and a hand-built view); now they share one. The screen is red in every look, as the
 * timer card's alarm and wake faces are; the look gives the big buttons their corner (a round pill in Material 2, the look's own
 * corner in the others).
 *
 * Build once per screen, in onCreate.
 */
class AlertScreenBuilder(private val def: CardDef, private val host: FaceHost) {

    fun build(context: Context): LinearLayout {
        val look = Look(context)
        val root = LinearLayout(context).apply {
            id = host.id(def.id)
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            setBackgroundColor(ContextCompat.getColor(context, R.color.expiredCardBackground))
            val pad = look.px(R.dimen.app_card_padding_cl)
            setPadding(pad, pad, pad, pad)
        }
        var previousWasButton = false
        for (part in def.parts) {
            root.addView(make(part, context, look), params(part, look, previousWasButton))
            if (part.type == "button") previousWasButton = true
        }
        return root
    }

    private fun color(context: Context, @ColorRes id: Int) = ContextCompat.getColor(context, id)

    private fun make(n: CardNode, context: Context, look: Look): View {
        val view: View = if (n.type == "button") button(n, context, look) else text(n, context, look)
        if (n.id != null) view.id = host.id(n.id)
        view.visibility = when (n.start) { "gone" -> View.GONE; "invisible" -> View.INVISIBLE; else -> View.VISIBLE }
        return view
    }

    private fun text(n: CardNode, context: Context, look: Look): TextView = TextView(context).apply {
        n.label?.let { text = if (n.role == "kicker") it.uppercase() else it }
        when (n.role) {
            "kicker" -> {
                look.size(this, R.dimen.app_text_size_md)
                setTextColor(color(context, R.color.app_red_lt))
                letterSpacing = ResourcesCompat.getFloat(context.resources, R.dimen.app_alert_letter_spacing)
            }
            "headline" -> {
                look.size(this, R.dimen.app_text_size_cl)
                setTextColor(Color.WHITE)
                typeface = Typeface.create(MEDIUM, Typeface.NORMAL)
                gravity = Gravity.CENTER
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
            }
            "counter" -> {
                look.size(this, R.dimen.app_text_size_cl)
                setTextColor(Color.WHITE)
                typeface = Typeface.MONOSPACE
            }
            "caption" -> {
                look.size(this, R.dimen.app_text_size_md)
                setTextColor(color(context, R.color.app_red_lt))
            }
            else -> {   // lead
                look.size(this, R.dimen.app_text_size_lg)
                setTextColor(color(context, R.color.alertLeadText))
                gravity = Gravity.CENTER
            }
        }
    }

    private fun button(n: CardNode, context: Context, look: Look): MaterialButton {
        val outlined = n.role == "big-outlined"
        val b = if (outlined) MaterialButton(context, null, com.google.android.material.R.attr.materialButtonOutlinedStyle) else MaterialButton(context)
        b.text = n.label
        look.size(b, R.dimen.app_text_size_xl)
        b.typeface = Typeface.create(MEDIUM, Typeface.NORMAL)
        if (outlined) {
            b.backgroundTintList = ColorStateList.valueOf(Color.TRANSPARENT)
            b.setTextColor(Color.WHITE)
            b.strokeColor = ColorStateList.valueOf(Color.WHITE)
        } else {
            b.backgroundTintList = ColorStateList.valueOf(Color.WHITE)
            b.setTextColor(color(context, R.color.stopButtonText))
        }
        b.cornerRadius =
            if (look.spec.chrome != Chrome.PLAIN) look.dp(look.spec.cornerDp ?: 0) else look.px(R.dimen.app_alarm_button_corner)
        return b
    }

    /** Where a part sits in the column: its size and the space after it (or before it, for the second button). */
    private fun params(n: CardNode, look: Look, afterButton: Boolean): LinearLayout.LayoutParams {
        val wrap = ViewGroup.LayoutParams.WRAP_CONTENT
        fun gap(@DimenRes id: Int) = look.px(id)
        if (n.type == "button") {
            return LinearLayout.LayoutParams(gap(R.dimen.app_alarm_button_width), gap(R.dimen.app_size_alarm)).apply {
                if (afterButton) topMargin = gap(R.dimen.app_spacing_md)
            }
        }
        return LinearLayout.LayoutParams(wrap, wrap).apply {
            when (n.role) {
                "kicker" -> bottomMargin = gap(R.dimen.app_spacing_lg)
                "headline" -> bottomMargin = gap(R.dimen.app_spacing_xl)
                "counter" -> bottomMargin = gap(R.dimen.app_spacing_md)
                "caption" -> bottomMargin = gap(R.dimen.app_size_row)
                "lead" -> { topMargin = gap(R.dimen.app_spacing_lg); bottomMargin = gap(R.dimen.app_card_padding_cl) }
            }
        }
    }

    private companion object {
        const val MEDIUM = "sans-serif-medium"
    }
}
