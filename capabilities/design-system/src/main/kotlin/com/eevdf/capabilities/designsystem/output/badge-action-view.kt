package com.eevdf.capabilities.designsystem.output

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.drawable.GradientDrawable
import android.os.SystemClock
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.eevdf.capabilities.designsystem.R

/**
 * A toolbar button with a small count badge, for a screen's filter: the filter icon in the bar's text color and, while the count is
 * above zero, a round badge on its corner (the bar's text color with the bar's own color as the number, so it reads on every
 * bar). Set it as a menu item's action view and call [setCount] whenever the number of chosen filters changes. Built in code; the
 * sizes are named dimens. [ink] and [behindInk] override the bar's colors for a bar the screen draws itself (the icon and badge color,
 * and the color of the number on the badge); a bar the look does not color leaves them out and takes the look's.
 */
class BadgeActionView(
    context: Context, ink: Int? = null, behindInk: Int? = null,
    /** The icon (the filter funnel unless a screen file names another with `icon`) and the accessibility text the button starts from. */
    iconRes: Int = R.drawable.ic_filter_24, private val label: String = "Filter",
) : FrameLayout(context) {

    private val palette = ScreenChrome.colors(context)
    private val icon = ImageView(context)
    private val badge = TextView(context)

    init {
        val size = resources.getDimensionPixelSize(R.dimen.app_btn_icon)
        icon.setImageResource(iconRes)
        icon.scaleType = ImageView.ScaleType.CENTER
        icon.imageTintList = ColorStateList.valueOf(ink ?: palette.onBar)
        val ripple = TypedValue()
        if (context.theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, ripple, true)) foreground = context.getDrawable(ripple.resourceId)
        isClickable = true
        isFocusable = true
        contentDescription = label
        addView(icon, LayoutParams(size, size))

        val badgeSize = resources.getDimensionPixelSize(R.dimen.app_badge_size)
        badge.gravity = Gravity.CENTER
        badge.setTextSize(TypedValue.COMPLEX_UNIT_PX, resources.getDimension(R.dimen.app_text_size_xs))
        badge.setTextColor(behindInk ?: palette.bar)
        badge.minWidth = badgeSize
        badge.minHeight = badgeSize
        val pad = resources.getDimensionPixelSize(R.dimen.app_spacing_sm)
        badge.setPadding(pad, 0, pad, 0)
        badge.background = GradientDrawable().apply {
            setColor(ink ?: palette.onBar)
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
        contentDescription = if (count > 0) "$label, $count chosen" else label
    }

    /** Draws the icon in [color] instead of the bar's text color. */
    fun setIconColor(color: Int) { icon.imageTintList = ColorStateList.valueOf(color) }

    // ── A button to hold ──────────────────────────────────────────────────────

    private var heldAction: (() -> Unit)? = null
    /** When the finger went down; 0 while nothing is held. */
    private var heldSince = 0L
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = resources.getDimension(R.dimen.app_swatch_picked_stroke)
        color = ContextCompat.getColor(context, R.color.app_color_error)
    }

    /**
     * [run] needs the button held for three seconds (7.89.0): a ring fills round the icon, and letting go or sliding off before it is full
     * does nothing but the button's click. Counted by the clock and not by an animation, which Android can be set to skip.
     */
    fun setOnHeld(run: () -> Unit) { heldAction = run }

    private val step = object : Runnable {
        override fun run() {
            if (heldSince == 0L) return
            invalidate()
            if (SystemClock.uptimeMillis() - heldSince < HOLD_MS) { postOnAnimation(this); return }
            endHold()
            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            heldAction?.invoke()
        }
    }

    private fun endHold() {
        heldSince = 0L
        isPressed = false
        removeCallbacks(step)
        invalidate()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (heldAction == null) return super.onTouchEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                heldSince = SystemClock.uptimeMillis()
                isPressed = true
                parent?.requestDisallowInterceptTouchEvent(true)
                postOnAnimation(step)
            }
            MotionEvent.ACTION_MOVE -> if (event.x < 0 || event.y < 0 || event.x > width || event.y > height) endHold()
            MotionEvent.ACTION_UP -> if (heldSince != 0L) { endHold(); performClick() }
            MotionEvent.ACTION_CANCEL -> endHold()
        }
        return true
    }

    override fun onDetachedFromWindow() {
        endHold()
        super.onDetachedFromWindow()
    }

    override fun onDrawForeground(canvas: Canvas) {
        super.onDrawForeground(canvas)
        if (heldSince == 0L) return
        val part = (SystemClock.uptimeMillis() - heldSince).toFloat() / HOLD_MS
        val inset = ring.strokeWidth
        val size = minOf(width, height) - 2 * inset
        val left = (width - size) / 2
        val top = (height - size) / 2
        canvas.drawArc(left, top, left + size, top + size, -90f, 360f * part.coerceAtMost(1f), false, ring)
    }

    private companion object {
        const val MAX = 99
        const val HOLD_MS = 3_000L
    }
}
