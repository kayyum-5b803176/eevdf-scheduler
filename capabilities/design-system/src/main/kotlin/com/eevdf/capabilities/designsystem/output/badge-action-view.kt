package com.eevdf.capabilities.designsystem.output

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import com.eevdf.capabilities.designsystem.R

/**
 * A toolbar button with a small count badge, for a screen's filter: the filter icon in the bar's text color and, while the count is
 * above zero, a round badge on its corner (the bar's text color with the bar's own color as the number, so it reads on every
 * bar). Set it as a menu item's action view and call [setCount] whenever the number of chosen filters changes. Built in code; the
 * sizes are named dimens.
 */
class BadgeActionView(context: Context) : FrameLayout(context) {

    private val palette = ScreenChrome.colors(context)
    private val icon = ImageView(context)
    private val badge = TextView(context)

    init {
        val size = resources.getDimensionPixelSize(R.dimen.app_btn_icon)
        icon.setImageResource(R.drawable.ic_filter_24)
        icon.scaleType = ImageView.ScaleType.CENTER
        icon.imageTintList = ColorStateList.valueOf(palette.onBar)
        val ripple = TypedValue()
        if (context.theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, ripple, true)) foreground = context.getDrawable(ripple.resourceId)
        isClickable = true
        isFocusable = true
        contentDescription = "Filter"
        addView(icon, LayoutParams(size, size))

        val badgeSize = resources.getDimensionPixelSize(R.dimen.app_badge_size)
        badge.gravity = Gravity.CENTER
        badge.setTextSize(TypedValue.COMPLEX_UNIT_PX, resources.getDimension(R.dimen.app_text_size_xs))
        badge.setTextColor(palette.bar)
        badge.minWidth = badgeSize
        badge.minHeight = badgeSize
        val pad = resources.getDimensionPixelSize(R.dimen.app_spacing_sm)
        badge.setPadding(pad, 0, pad, 0)
        badge.background = GradientDrawable().apply {
            setColor(palette.onBar)
            cornerRadius = badgeSize.toFloat()
        }
        badge.visibility = GONE
        val offset = resources.getDimensionPixelSize(R.dimen.app_badge_offset)
        addView(badge, LayoutParams(LayoutParams.WRAP_CONTENT, badgeSize, Gravity.TOP or Gravity.END).apply { topMargin = offset; marginEnd = offset })
    }

    /** Shows [count] on the badge; zero hides it. */
    fun setCount(count: Int) {
        badge.text = if (count > MAX) "$MAX+" else count.toString()
        badge.visibility = if (count > 0) VISIBLE else GONE
        contentDescription = if (count > 0) "Filter, $count chosen" else "Filter"
    }

    private companion object { const val MAX = 99 }
}
