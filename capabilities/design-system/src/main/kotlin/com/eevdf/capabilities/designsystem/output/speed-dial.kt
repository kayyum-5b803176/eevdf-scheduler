package com.eevdf.capabilities.designsystem.output

import android.content.res.ColorStateList
import android.graphics.Typeface
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.DrawableRes
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import com.eevdf.capabilities.designsystem.R
import com.eevdf.capabilities.designsystem.entities.Chrome
import com.google.android.material.card.MaterialCardView
import com.google.android.material.floatingactionbutton.FloatingActionButton

/** One action of the add button's speed dial. A disabled one is shown dimmed, and a tap still reaches the screen (to say it is not ready). */
class SpeedDialItem(val label: String, @DrawableRes val icon: Int, val enabled: Boolean = true)

/**
 * The add button's speed dial: a stack of rows, each a small round button with its label on the left, in the look's colors and
 * corners (a square-cornered look gets rounded-square buttons). The label card and the button are the same height (one named size),
 * and the rows are spaced like any two cards: each has the card gap above and below it. The screen gives the items and what a tap
 * does; it keeps the stack, shows and hides it, and animates the rows.
 */
object SpeedDial {

    /**
     * Puts one row per item into [stack] (top to bottom, replacing what it held) and returns the rows, in the same order. A tap on a
     * row, its label or its button calls [onTap] with the item's position and the tapped view.
     */
    fun fill(stack: LinearLayout, items: List<SpeedDialItem>, onTap: (index: Int, view: View) -> Unit): List<View> {
        val context = stack.context
        val look = Look(context)
        val res = context.resources
        val themed = isThemed(look)
        val accent = ThemeColors.accent(context, if (themed) look.p.accent else ContextCompat.getColor(context, R.color.colorAccent))
        val onAccent = ThemeColors.onAccent(context, if (themed) look.p.onAccent else ContextCompat.getColor(context, R.color.app_white), accent)
        val labelColor = if (themed) look.p.text else ContextCompat.getColor(context, R.color.app_text_body)
        val gap = res.getDimensionPixelSize(R.dimen.app_spacing_md)          // between the label and its button
        val cardGap = TaskCardStyler.gapPx(context)                          // the gap every card has, whatever the density setting
        val rowHeight = res.getDimensionPixelSize(R.dimen.app_speed_dial_size)
        val disabledAlpha = ResourcesCompat.getFloat(res, R.dimen.app_speed_dial_disabled_alpha)

        stack.removeAllViews()
        return items.mapIndexed { index, item ->
            val card = MaterialCardView(context).apply {
                // The app theme's default card style pads the content on every side; the label has its own side padding only.
                setContentPadding(0, 0, 0, 0)
                if (look.spec.chrome != Chrome.PLAIN) {
                    ThemedChrome.shape(this, look)
                } else {
                    radius = res.getDimension(R.dimen.app_card_corner_radius)
                    cardElevation = res.getDimension(R.dimen.app_card_elevation)
                    strokeWidth = res.getDimensionPixelSize(R.dimen.app_card_stroke_width)
                    setCardBackgroundColor(ContextCompat.getColor(context, R.color.cardBackground))
                }
            }
            card.addView(TextView(context).apply {
                gravity = Gravity.CENTER_VERTICAL
                text = item.label
                setTextSize(TypedValue.COMPLEX_UNIT_PX, res.getDimension(R.dimen.app_text_size_md))
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                setTextColor(labelColor)
                val h = res.getDimensionPixelSize(R.dimen.app_card_padding_xs)
                setPadding(h, 0, h, 0)
            }, ViewGroup.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT))

            val button = FloatingActionButton(context).apply {
                customSize = rowHeight
                setImageResource(item.icon)
                backgroundTintList = ColorStateList.valueOf(accent)
                imageTintList = ColorStateList.valueOf(onAccent)
                contentDescription = item.label
                squareIfLook(this, look)
            }

            LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                clipChildren = false
                clipToPadding = false
                isClickable = true
                isFocusable = true
                addView(card, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, rowHeight).apply { marginEnd = gap })
                addView(button, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
                if (!item.enabled) { card.alpha = disabledAlpha; button.alpha = disabledAlpha }
                val click = View.OnClickListener { onTap(index, it) }
                setOnClickListener(click)
                button.setOnClickListener(click)
                stack.addView(this, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = cardGap; bottomMargin = cardGap })
            }
        }
    }

    /** The add button itself, in the look's accent (and corners), to match the dial. Call each time the screen comes to the front. */
    fun styleMain(fab: FloatingActionButton) {
        val context = fab.context
        val look = Look(context)
        val themed = isThemed(look)
        val accent = ThemeColors.accent(context, if (themed) look.p.accent else ContextCompat.getColor(context, R.color.colorAccent))
        fab.backgroundTintList = ColorStateList.valueOf(accent)
        fab.imageTintList = ColorStateList.valueOf(ThemeColors.onAccent(context, if (themed) look.p.onAccent else ContextCompat.getColor(context, android.R.color.white), accent))
        squareIfLook(fab, look)
    }

    /** The Quick Action button, in the look's bar colour (the app's primary in Material 2), so it reads as the add button's partner, with the same corners. */
    fun styleSecondary(fab: FloatingActionButton) {
        val context = fab.context
        val look = Look(context)
        val themed = isThemed(look)
        val own = if (themed) look.p.bar else ContextCompat.getColor(context, R.color.colorPrimary)
        val quick = ThemeColors.quick(context, own)
        fab.backgroundTintList = ColorStateList.valueOf(quick)
        fab.imageTintList = ColorStateList.valueOf(ThemeColors.onQuick(context, if (themed) look.p.onBar else ContextCompat.getColor(context, android.R.color.white), quick))
        squareIfLook(fab, look)
    }

    private fun isThemed(look: Look) = look.spec.chrome != Chrome.PLAIN || look.p.page != 0

    /** Bootstrap's square-cornered look draws its buttons as rounded squares; every other look keeps the round button. */
    private fun squareIfLook(fab: FloatingActionButton, look: Look) {
        if (look.spec.chrome == Chrome.HEADER_STRIP) {
            fab.shapeAppearanceModel = fab.shapeAppearanceModel.withCornerSize(fab.context.resources.getDimension(R.dimen.app_fab_square_corner))
        }
    }
}
