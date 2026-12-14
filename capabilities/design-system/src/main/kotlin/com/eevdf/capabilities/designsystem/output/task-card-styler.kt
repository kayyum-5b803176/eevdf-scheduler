package com.eevdf.capabilities.designsystem.output

import android.content.Context
import android.view.View
import androidx.annotation.ColorRes
import androidx.cardview.widget.CardView
import androidx.core.content.ContextCompat
import com.eevdf.capabilities.designsystem.R
import com.eevdf.capabilities.designsystem.entities.Chrome

/** What the builder worked out for one task card, kept on the card so a bind never has to look the theme up again. */
internal class CardPaint(val themed: Boolean, val surface: Int, val elevation: Float) {
    /** The full-width strips a look adds above and below the body (Bootstrap), and the width its start side gives the running bar. */
    var edges: List<View> = emptyList()
    var inset: Int = 0
}

/**
 * The part of the task card the list repaints on every bind: its surface and its lift. A task that is running, has a deadline
 * or is over its quota changes the card's color; every other task shows the look's own surface. The Material 2 look keeps the
 * app's own colors and the lift the adapter asks for, exactly as before; the other looks keep their own lift so a flat look
 * stays flat.
 */
object TaskCardStyler {

    private const val HALF = 2f

    /** [stateColor] is the color of the card's state (running, deadline, ...), or null when the task has none. */
    fun paint(card: CardView, elevation: Float, @ColorRes stateColor: Int?) {
        val context = card.context
        val look = card.getTag(R.id.task_card_paint) as? CardPaint
        if (look == null || !look.themed) {
            // The plain look takes the corner from the density settings, as the other cards do (square at the lowest level).
            card.radius = context.resources.displayMetrics.density * LayoutTokenPrefs.current(context).cornerRadiusDp
            card.cardElevation = elevation
            card.setCardBackgroundColor(ContextCompat.getColor(context, stateColor ?: R.color.cardBackground))
        } else {
            card.cardElevation = look.elevation
            card.setCardBackgroundColor(if (stateColor != null) ContextCompat.getColor(context, stateColor) else look.surface)
        }
    }

    /**
     * Keeps a look's full-width strips (the Bootstrap header and footer) in line with the card's body: their sides take the
     * content's padding, which the density settings change, and the start side also the running bar's width. Called on every
     * bind with the content padding the list just applied; it does nothing for a look without strips.
     */
    fun alignEdges(card: View, startPadding: Int, endPadding: Int) {
        val paint = card.getTag(R.id.task_card_paint) as? CardPaint ?: return
        for (v in paint.edges) v.setPadding(startPadding + paint.inset, v.paddingTop, endPadding, v.paddingBottom)
    }

    /** The one bar size of a look, for every bar on the card (task, notice, quota): thin and square, or 6dp. */
    @androidx.annotation.DimenRes
    internal fun barDimen(chrome: Chrome): Int = when (chrome) {
        Chrome.HEADER_STRIP, Chrome.FLAT_TILE, Chrome.SHADOW_CARD -> R.dimen.app_bar_track
        else -> R.dimen.app_bar_notice
    }

    /** Whether a look's bars have round ends. */
    internal fun barRounded(chrome: Chrome): Boolean = chrome == Chrome.TONAL_CARD || chrome == Chrome.DIVIDED_HEADER

    /** The thickness of a bar in this look. */
    fun barPx(context: Context): Int = Look(context).let { it.px(barDimen(it.spec.chrome)) }

    /** The corner of a bar's outer ends in this look; 0 for a square look. */
    fun barRadiusPx(context: Context): Float = Look(context).let { if (barRounded(it.spec.chrome)) it.px(barDimen(it.spec.chrome)) / 2f else 0f }

    /** The gap between the parts of a notice bar. */
    fun barGapPx(context: Context): Int = context.resources.getDimensionPixelSize(R.dimen.app_bar_segment_gap)

    /** The space round a card: half the outer margin on each side, so two cards sit one margin apart, as the other cards do. */
    fun gapPx(context: Context): Int =
        Math.round(context.resources.displayMetrics.density * LayoutTokenPrefs.current(context).outerMarginDp / HALF)

    /** What one nesting level adds to a card's start margin. */
    fun indentPx(context: Context, depth: Int): Int = depth * context.resources.getDimensionPixelSize(R.dimen.app_depth_indent)

    /** The content's end padding: the density padding, but never less than the running bar's width, so both sides match. */
    fun endPaddingPx(context: Context, contentPadding: Int): Int =
        maxOf(contentPadding, context.resources.getDimensionPixelSize(R.dimen.app_running_bar))

    /** Changes when the person picks another look, so the list knows its cards must be built again. */
    fun signature(context: Context): String {
        val look = Look(context)
        return "${look.spec.theme}-${look.spec.version}-${ThemedInputs.isNight(context)}-${ThemeColors.color(context, ThemeRole.ACCENT)}-${ThemeColors.color(context, ThemeRole.PAGE)}"
    }
}
