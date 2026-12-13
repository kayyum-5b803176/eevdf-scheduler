package com.eevdf.capabilities.designsystem.output

import android.content.Context
import android.view.View
import androidx.annotation.ColorRes
import androidx.cardview.widget.CardView
import androidx.core.content.ContextCompat
import com.eevdf.capabilities.designsystem.R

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

    /** [stateColor] is the color of the card's state (running, deadline, ...), or null when the task has none. */
    fun paint(card: CardView, elevation: Float, @ColorRes stateColor: Int?) {
        val context = card.context
        val look = card.getTag(R.id.task_card_paint) as? CardPaint
        if (look == null || !look.themed) {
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
    fun alignEdges(card: View, contentPadding: Int) {
        val paint = card.getTag(R.id.task_card_paint) as? CardPaint ?: return
        for (v in paint.edges) v.setPadding(contentPadding + paint.inset, v.paddingTop, contentPadding, v.paddingBottom)
    }

    /** Changes when the person picks another look, so the list knows its cards must be built again. */
    fun signature(context: Context): String {
        val look = Look(context)
        return "${look.spec.theme}-${look.spec.version}-${ThemedInputs.isNight(context)}"
    }
}
