package com.eevdf.capabilities.designsystem.output

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.eevdf.capabilities.designsystem.R
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog

/**
 * A page that slides up from the bottom to explain ONE thing: a title and a few lines of text. It is what a
 * card's info icon opens — see `SkeletonCardEntity.info` — so each sheet carries only the text of the card whose
 * icon was tapped.
 *
 *     InfoSheet.show(context, "linux preemption rule", "for alarm and timer wakes.\n\nwhen on, …")
 *
 * Blank lines in [body] start a new paragraph. The sheet opens fully (it is a reading page, not a drawer with a
 * resting height), is as tall as its text and scrolls inside itself when the text is longer than the screen.
 * It closes by swiping down, tapping the dimmed area or going back; it has no button and nothing to answer.
 *
 * Colours, text sizes and spacing come from the design tokens, so it follows light / dark mode and the live
 * token scale like every other piece of the design system. The round bubble ([InfoBubble]) stays what it was —
 * the wake prompt's title row still uses it.
 */
object InfoSheet {

    private const val HANDLE_WIDTH_DP = 32f
    private const val HANDLE_HEIGHT_DP = 4f

    fun show(context: Context, title: CharSequence, body: CharSequence) {
        val res = context.resources
        val density = res.displayMetrics.density
        val padding = res.getDimensionPixelSize(R.dimen.app_card_padding_md)
        val gap = res.getDimensionPixelSize(R.dimen.app_spacing_md)

        val column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(padding, gap, padding, padding * 2)
        }

        // Drag handle: a small rounded bar, centred.
        column.addView(View(context).apply {
            background = GradientDrawable().apply {
                setColor(ContextCompat.getColor(context, R.color.divider))
                cornerRadius = HANDLE_HEIGHT_DP * density
            }
            layoutParams = LinearLayout.LayoutParams((HANDLE_WIDTH_DP * density).toInt(), (HANDLE_HEIGHT_DP * density).toInt()).apply {
                gravity = android.view.Gravity.CENTER_HORIZONTAL
                bottomMargin = padding
            }
        })

        column.addView(TextView(context).apply {
            text = title
            setTextColor(ContextCompat.getColor(context, R.color.app_text_title))
            setTextSize(TypedValue.COMPLEX_UNIT_PX, res.getDimension(R.dimen.app_text_size_lg))
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        })

        body.toString().split("\n\n").map { it.trim() }.filter { it.isNotEmpty() }.forEach { paragraph ->
            column.addView(TextView(context).apply {
                text = paragraph
                setTextColor(ContextCompat.getColor(context, R.color.app_text_body))
                setTextSize(TypedValue.COMPLEX_UNIT_PX, res.getDimension(R.dimen.app_text_size_md))
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = gap * 2
                }
            })
        }

        val scroll = ScrollView(context).apply {
            addView(column)
            // Rounded top corners in the card colour.
            background = GradientDrawable().apply {
                setColor(ContextCompat.getColor(context, R.color.cardBackground))
                val r = res.getDimension(R.dimen.app_card_corner_radius)
                cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
            }
        }

        val dialog = BottomSheetDialog(context)
        dialog.setContentView(scroll)
        // The dialog's own sheet container paints a background of its own; ours is the one to show.
        (scroll.parent as? View)?.setBackgroundColor(Color.TRANSPARENT)
        dialog.behavior.apply {
            skipCollapsed = true
            state = BottomSheetBehavior.STATE_EXPANDED
        }
        dialog.show()
    }
}
