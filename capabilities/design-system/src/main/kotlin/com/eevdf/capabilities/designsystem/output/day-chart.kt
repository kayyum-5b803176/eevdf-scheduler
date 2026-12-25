package com.eevdf.capabilities.designsystem.output

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.MotionEvent
import android.view.View
import com.eevdf.capabilities.designsystem.R

/**
 * A chart of one day: the hours along the top and one row per name, its bars showing when. The design system owns every size (from
 * dimens.xml) and color (the saved theme's); a screen's code says only the rows, the time shown and what a tap on a bar does.
 */
public class DayChart(context: Context) : View(context) {

    /** [id] comes back in the tap. */
    public class Bar(public val start: Long, public val end: Long, public val id: Int)
    public class Row(public val label: String, public val bars: List<Bar>)

    private val look = Look(context)
    private val rowHeight = look.px(R.dimen.app_size_row)
    private val axisHeight = look.px(R.dimen.app_spacing_cl)
    private val gap = look.px(R.dimen.app_spacing_sm).toFloat()
    private val barMin = look.px(R.dimen.app_spacing_cs).toFloat()
    private val fingerSlop = look.px(R.dimen.app_spacing_cl).toFloat()

    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = resources.getDimension(R.dimen.app_text_size_sm); color = look.chart.text }
    private val hour = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = resources.getDimension(R.dimen.app_text_size_xs); color = look.chart.hint }
    private val line = Paint().apply { strokeWidth = look.px(R.dimen.app_hairline).toFloat(); color = (look.chart.hint and 0x00FFFFFF) or FAINT }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = look.chart.cognitive }

    private var rows: List<Row> = emptyList()
    private var from = 0L
    private var to = 1L
    private var ticks: List<Pair<Long, String>> = emptyList()
    private var onTap: (Int) -> Unit = {}
    private var touchX = 0f
    private var touchY = 0f

    /** Shows [rows] between [from] and [to], with [ticks] (a time and its text) along the top. */
    public fun show(rows: List<Row>, from: Long, to: Long, ticks: List<Pair<Long, String>>, onTap: (Int) -> Unit) {
        this.rows = rows; this.from = from; this.to = maxOf(to, from + 1); this.ticks = ticks; this.onTap = onTap
        visibility = if (rows.isEmpty()) GONE else VISIBLE
        contentDescription = rows.joinToString { "${it.label}: ${it.bars.size} runs" }
        requestLayout()
        invalidate()
    }

    override fun onMeasure(widthSpec: Int, heightSpec: Int) =
        setMeasuredDimension(MeasureSpec.getSize(widthSpec), axisHeight + rows.size * rowHeight)

    private fun x(at: Long): Float = (at - from).toFloat() / (to - from) * width

    override fun onDraw(canvas: Canvas) {
        var free = 0f   // a text that would touch the one before it is left out
        for ((at, text) in ticks) {
            val x = x(at)
            canvas.drawLine(x, axisHeight.toFloat(), x, height.toFloat(), line)
            val wide = hour.measureText(text)
            val left = (x - wide / 2).coerceIn(0f, maxOf(0f, width - wide))
            if (left >= free) { canvas.drawText(text, left, axisHeight - gap, hour); free = left + wide + gap }
        }
        rows.forEachIndexed { i, row ->
            val top = (axisHeight + i * rowHeight).toFloat()
            val base = top + gap - label.ascent()
            canvas.drawText(row.label, 0f, base, label)
            for (bar in row.bars) {
                val left = x(bar.start)
                canvas.drawRect(left, base + label.descent() + gap, maxOf(x(bar.end), left + barMin), top + rowHeight - gap, fill)
            }
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> { touchX = event.x; touchY = event.y; return true }
            MotionEvent.ACTION_UP -> { touchX = event.x; touchY = event.y; return performClick() }
        }
        return super.onTouchEvent(event)
    }

    /** The bar nearest to the finger in the touched row, so a very short run can be tapped too. */
    override fun performClick(): Boolean {
        super.performClick()
        val row = rows.getOrNull(((touchY - axisHeight) / rowHeight).toInt()) ?: return true
        val distance = { bar: Bar -> maxOf(x(bar.start) - touchX, touchX - x(bar.end), 0f) }
        row.bars.minByOrNull(distance)?.takeIf { distance(it) <= fingerSlop }?.let { onTap(it.id) }
        return true
    }

    private companion object { const val FAINT = 0x40000000 }
}
