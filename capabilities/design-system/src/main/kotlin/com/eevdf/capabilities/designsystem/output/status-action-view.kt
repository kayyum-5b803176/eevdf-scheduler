package com.eevdf.capabilities.designsystem.output

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import androidx.annotation.DrawableRes
import androidx.core.content.ContextCompat
import com.eevdf.capabilities.designsystem.R

/**
 * A toolbar button that is an icon with a small status dot in its top-right corner (the Sync and Schedule next buttons). Give it
 * to a menu item as its action view; the screen colors the dot ([dot]'s `backgroundTintList`) and may animate the [icon].
 * The icon takes the bar's color through [MainChrome.tintMenu], like every other icon of the bar.
 */
class StatusActionView(context: Context, @DrawableRes iconRes: Int, description: String) : FrameLayout(context) {

    /** The button's icon. */
    val icon: ImageView

    /** The status dot. Its drawable is a circle; the screen sets the color with `backgroundTintList`. */
    val dot: View

    init {
        val res = context.resources
        isClickable = true
        isFocusable = true
        val ripple = TypedValue()
        if (context.theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, ripple, true)) setBackgroundResource(ripple.resourceId)
        layoutParams = ViewGroupLayout.square(res.getDimensionPixelSize(R.dimen.app_size_row))

        icon = ImageView(context).apply {
            setImageResource(iconRes)
            imageTintList = android.content.res.ColorStateList.valueOf(ContextCompat.getColor(context, android.R.color.white))
            contentDescription = description
        }
        val iconSize = res.getDimensionPixelSize(R.dimen.app_icon)
        addView(icon, LayoutParams(iconSize, iconSize, Gravity.CENTER))

        val dotSize = res.getDimensionPixelSize(R.dimen.app_status_dot)
        val inset = res.getDimensionPixelSize(R.dimen.app_status_dot_inset)
        dot = View(context).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(ContextCompat.getColor(context, android.R.color.darker_gray))
            }
            elevation = res.getDimension(R.dimen.app_status_dot_lift)
        }
        addView(dot, LayoutParams(dotSize, dotSize, Gravity.TOP or Gravity.END).apply {
            topMargin = inset
            marginEnd = inset
        })
    }

    private object ViewGroupLayout {
        fun square(px: Int) = android.view.ViewGroup.LayoutParams(px, px)
    }
}
