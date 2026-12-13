package com.eevdf.capabilities.designsystem.output

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.ShapeDrawable
import android.graphics.drawable.shapes.OvalShape
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import com.eevdf.capabilities.designsystem.R

/** One day of the month grid: its number, whether it is today or still ahead, and up to three task colors for its dots. */
public class CalendarDay(
    public val day: Int,
    public val today: Boolean,
    public val future: Boolean,
    public val dots: List<Int>,
    /** True when more tasks ran than the three dots show: a small "+" follows them. */
    public val more: Boolean,
)

/**
 * A month grid: a weekday header and rows of day cells. The design system owns every size (cell, dot, margins, text, all from
 * dimens.xml) and every color (the saved theme's); a screen's code only says which weekday the month starts on, what each day
 * holds and what a tap or a long press does. Bound through `screen.calendar(id)`.
 */
public class CalendarGrid internal constructor(context: Context) : LinearLayout(context) {
    private val look = Look(context)
    private val header = LinearLayout(context)
    private val grid = LinearLayout(context).apply { orientation = VERTICAL }

    init {
        orientation = VERTICAL
        header.orientation = HORIZONTAL
        addView(header, LayoutParams(LayoutParams.MATCH_PARENT, look.px(R.dimen.app_calendar_header)))
        addView(grid, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        listOf("Su", "Mo", "Tu", "We", "Th", "Fr", "Sa").forEach { d ->
            header.addView(text(d, R.dimen.app_text_calendar_weekday, look.chart.hint, bold = true).apply {
                gravity = Gravity.CENTER
                layoutParams = LayoutParams(0, LayoutParams.MATCH_PARENT, 1f)
            })
        }
    }

    /**
     * Draws the month. [firstWeekday] is 0 for a month that starts on Sunday, up to 6 for Saturday. A day that is not [CalendarDay.future]
     * can be tapped ([onTap]) or held ([onHold]); each gets the day of the month.
     */
    public fun show(firstWeekday: Int, days: List<CalendarDay>, onTap: (Int) -> Unit, onHold: (Int) -> Unit) {
        grid.removeAllViews()
        val rows = (firstWeekday + days.size + 6) / 7
        var row: LinearLayout? = null
        for (cellIdx in 0 until rows * 7) {
            if (cellIdx % 7 == 0) {
                row = LinearLayout(context).apply { orientation = HORIZONTAL }
                grid.addView(row, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
            }
            val day = days.getOrNull(cellIdx - firstWeekday)?.takeIf { cellIdx >= firstWeekday }
            val cell = cell(day)
            if (day != null && !day.future) {
                cell.setOnClickListener { onTap(day.day) }
                cell.setOnLongClickListener { onHold(day.day); true }
            }
            row?.addView(cell)
        }
    }

    private fun cell(day: CalendarDay?): View {
        val c = look.chart
        val hair = look.px(R.dimen.app_hairline)
        val outer = LinearLayout(context).apply {
            orientation = VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            layoutParams = LayoutParams(0, look.px(R.dimen.app_calendar_cell), 1f).apply { setMargins(hair, hair, hair, hair) }
            if (day?.today == true) setBackgroundColor(c.today)
        }
        if (day == null) return outer
        val color = when {
            day.today -> c.cognitive
            day.future -> (c.hint and 0x00FFFFFF) or FADED
            else -> c.text
        }
        outer.addView(text("${day.day}", R.dimen.app_text_calendar_day, color, bold = day.today).apply {
            gravity = Gravity.CENTER
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, look.px(R.dimen.app_calendar_day_label))
        })
        if (day.dots.isNotEmpty() && !day.future) {
            val dots = LinearLayout(context).apply {
                orientation = HORIZONTAL
                gravity = Gravity.CENTER_HORIZONTAL
                layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, look.px(R.dimen.app_calendar_dot_row)).apply { topMargin = look.px(R.dimen.app_spacing_cs) }
            }
            val size = look.px(R.dimen.app_calendar_dot)
            day.dots.take(MAX_DOTS).forEach { dotColor ->
                dots.addView(dot(context, dotColor), LayoutParams(size, size).apply { marginEnd = look.px(R.dimen.app_spacing_cs) })
            }
            if (day.more) dots.addView(text("+", R.dimen.app_text_calendar_more, c.hint).apply { gravity = Gravity.CENTER })
            outer.addView(dots)
        }
        return outer
    }

    private fun text(value: String, @androidx.annotation.DimenRes size: Int, color: Int, bold: Boolean = false) = TextView(context).apply {
        text = value
        look.size(this, size)
        setTextColor(color)
        if (bold) setTypeface(null, Typeface.BOLD)
    }

    internal companion object {
        private const val MAX_DOTS = 3
        private const val FADED = 0x80000000.toInt()

        /** A filled circle in [color]; the caller sets its size. */
        fun dot(context: Context, color: Int): View = View(context).apply {
            background = ShapeDrawable(OvalShape()).also { it.paint.color = color }
        }
    }
}
