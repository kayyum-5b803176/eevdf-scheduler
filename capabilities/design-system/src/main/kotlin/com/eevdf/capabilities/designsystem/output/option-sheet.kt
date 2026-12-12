package com.eevdf.capabilities.designsystem.output

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.eevdf.capabilities.designsystem.R
import com.google.android.material.button.MaterialButton
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog

/**
 * The bottom-sheet form of [OptionDialog]: the same rows (a radio mark and the option's name, nothing else), shown in a
 * sheet that slides up from the bottom, the way [InfoSheet] does.
 *
 *     OptionSheet.show(context, "hoist level", listOf("sibling", "root"), selected = "sibling") { picked -> … }
 *
 * It has a drag handle and the title, then the options from the top. Tapping a row picks it and closes the sheet.
 * Swiping down, tapping the dimmed area or Back close it without a change. It is as tall as its rows and scrolls inside
 * itself when they do not fit. Like [InfoSheet] it is built in code: no layout file, no manifest entry.
 */
object OptionSheet {

    private const val HANDLE_WIDTH_DP = 32f
    private const val HANDLE_HEIGHT_DP = 4f

    fun show(
        context: Context,
        title: CharSequence,
        options: List<String>,
        selected: String?,
        onPick: (String) -> Unit,
    ) = present(context, title) { column, dialog ->
        OptionRows.addTo(column, options, selected) { option ->
            onPick(option)
            dialog.dismiss()
        }
    }

    /**
     * The sheet for choosing SEVERAL options: the drag handle, then the rows (a radio-style mark and the name, no title
     * and no lines between rows), then a Close button at the bottom. Every tap calls [onChange] with the whole chosen set
     * at once, so nothing needs saving; the sheet closes with the Close button, a swipe down, a tap on the dimmed area or
     * Back.
     */
    fun showMany(
        context: Context,
        options: List<String>,
        selected: Set<String>,
        onChange: (Set<String>) -> Unit,
    ) = present(context, title = null) { column, dialog ->
        OptionRows.addMarks(column, options, selected, onChange)
        val padding = context.resources.getDimensionPixelSize(R.dimen.app_card_padding_md)
        column.addView(
            MaterialButton(context, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
                text = "Close"
                setOnClickListener { dialog.dismiss() }
            },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                setMargins(padding, padding, padding, 0)
            },
        )
    }

    private fun present(context: Context, title: CharSequence?, addRows: (LinearLayout, BottomSheetDialog) -> Unit) {
        val res = context.resources
        val density = res.displayMetrics.density
        val padding = res.getDimensionPixelSize(R.dimen.app_card_padding_md)
        val gap = res.getDimensionPixelSize(R.dimen.app_spacing_md)
        val dialog = BottomSheetDialog(context)

        val column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, gap, 0, padding)
        }

        // Drag handle.
        column.addView(View(context).apply {
            background = GradientDrawable().apply {
                setColor(ContextCompat.getColor(context, R.color.divider))
                cornerRadius = HANDLE_HEIGHT_DP * density
            }
            layoutParams = LinearLayout.LayoutParams((HANDLE_WIDTH_DP * density).toInt(), (HANDLE_HEIGHT_DP * density).toInt()).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                bottomMargin = padding
            }
        })

        if (title != null) {
            column.addView(TextView(context).apply {
                text = title
                setTextColor(ContextCompat.getColor(context, R.color.app_text_title))
                setTextSize(TypedValue.COMPLEX_UNIT_PX, res.getDimension(R.dimen.app_text_size_lg))
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                setPadding(padding, 0, padding, gap)
            })
        }

        addRows(column, dialog)

        val scroll = ScrollView(context).apply {
            addView(column)
            // Rounded top corners in the card colour.
            background = GradientDrawable().apply {
                setColor(ContextCompat.getColor(context, R.color.cardBackground))
                val r = res.getDimension(R.dimen.app_card_corner_radius)
                cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
            }
        }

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
