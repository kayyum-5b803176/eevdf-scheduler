package com.eevdf.capabilities.designsystem.output

import android.app.Dialog
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.eevdf.capabilities.designsystem.R

/**
 * A full-screen page, shown as a dialog, for choosing ONE of a few options. It is what a `choice` card's hamburger
 * opens, and the one place that decides how such a choice looks — every screen that has a `choice` shares it:
 *
 *     OptionDialog.show(context, "hoist level", listOf("sibling", "root"), selected = "sibling") { picked -> … }
 *
 * It covers the whole screen. A header row has the close button (X) and the title; the options start right under it,
 * one full-width row each: a radio mark and the option's name, nothing else. Tapping a row picks it and closes the page.
 * The X, the Back button and nothing else close it without a change. It is not an activity: it needs no manifest entry
 * and no layout file, and it exists only while it is showing. Long lists scroll.
 *
 * Colours, text sizes and spacing come from the design tokens, so it follows light / dark mode like the rest.
 */
object OptionDialog {

    fun show(
        context: Context,
        title: CharSequence,
        options: List<String>,
        selected: String?,
        onPick: (String) -> Unit,
    ) {
        val res = context.resources
        val density = res.displayMetrics.density
        val padding = res.getDimensionPixelSize(R.dimen.app_card_padding_md)
        val gap = res.getDimensionPixelSize(R.dimen.app_spacing_md)
        val hairline = res.getDimensionPixelSize(R.dimen.app_divider)
        val dividerColor = ContextCompat.getColor(context, R.color.divider)
        val dialog = Dialog(context)

        val column = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }

        // Header: close button, then the title.
        column.addView(
            LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(gap, gap, padding, gap)
                addView(
                    ImageButton(context).apply {
                        setImageResource(R.drawable.outline_close_24)
                        imageTintList = ColorStateList.valueOf(ContextCompat.getColor(context, R.color.app_text_title))
                        background = null
                        contentDescription = "close"
                        setOnClickListener { dialog.dismiss() }
                    },
                    LinearLayout.LayoutParams((48f * density).toInt(), (48f * density).toInt()),
                )
                addView(TextView(context).apply {
                    text = title
                    setTextColor(ContextCompat.getColor(context, R.color.app_text_title))
                    setTextSize(TypedValue.COMPLEX_UNIT_PX, res.getDimension(R.dimen.app_text_size_lg))
                    typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                    setPadding(gap, 0, 0, 0)
                })
            },
            ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT),
        )
        column.addView(rule(context, hairline, dividerColor))

        // Options: radio mark + name, one row each, from the top.
        OptionRows.addTo(column, options, selected) { option ->
            onPick(option)
            dialog.dismiss()
        }

        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.setContentView(ScrollView(context).apply { addView(column) })
        dialog.window?.apply {
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            setBackgroundDrawable(ColorDrawable(ContextCompat.getColor(context, R.color.screenBackground)))
        }
        dialog.show()
    }

    private fun rule(context: Context, height: Int, color: Int) = View(context).apply {
        setBackgroundColor(color)
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, height)
    }
}

/**
 * The rows both option pickers ([OptionDialog] and [OptionSheet]) show: a radio mark and the option's name, full width,
 * one hairline under each. The whole row is the tap target. Nothing else is ever on a row.
 */
internal object OptionRows {
    fun addTo(column: LinearLayout, options: List<String>, selected: String?, onPick: (String) -> Unit) {
        val context = column.context
        val res = context.resources
        val padding = res.getDimensionPixelSize(R.dimen.app_card_padding_md)
        val gap = res.getDimensionPixelSize(R.dimen.app_spacing_md)
        val hairline = res.getDimensionPixelSize(R.dimen.app_divider)
        val dividerColor = ContextCompat.getColor(context, R.color.divider)
        for (option in options) {
            column.addView(
                LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(padding, padding, padding, padding)
                    isClickable = true
                    addView(RadioButton(context).apply {
                        isChecked = option == selected
                        isClickable = false     // the whole row is the target
                        isFocusable = false
                    })
                    addView(TextView(context).apply {
                        text = option
                        setTextColor(ContextCompat.getColor(context, R.color.app_text_body))
                        setTextSize(TypedValue.COMPLEX_UNIT_PX, res.getDimension(R.dimen.app_text_size_lg))
                        setPadding(gap, 0, 0, 0)
                    })
                    setOnClickListener { onPick(option) }
                },
                ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT),
            )
            column.addView(View(context).apply {
                setBackgroundColor(dividerColor)
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, hairline)
            })
        }
    }

    /**
     * Rows for choosing SEVERAL, with no lines between them: a radio-style mark and the name, each row as tall as a
     * standard single-line list item (the same as the rows of an AlertDialog's list), so the spacing matches the
     * dialogs they replace. Tapping a row flips that option's mark and calls [onChange] with the whole new set at once —
     * there is no Save to press. [selected] is read once; the rows keep their own state after that.
     */
    fun addMarks(column: LinearLayout, options: List<String>, selected: Set<String>, onChange: (Set<String>) -> Unit) {
        val context = column.context
        val res = context.resources
        val padding = res.getDimensionPixelSize(R.dimen.app_card_padding_md)
        val gap = res.getDimensionPixelSize(R.dimen.app_spacing_md)
        val rowHeight = TypedValue().let {
            if (context.theme.resolveAttribute(androidx.appcompat.R.attr.listPreferredItemHeightSmall, it, true))
                TypedValue.complexToDimensionPixelSize(it.data, res.displayMetrics)
            else (48f * res.displayMetrics.density).toInt()
        }
        val now = selected.toMutableSet()
        for (option in options) {
            val mark = RadioButton(context).apply {
                isChecked = option in now
                isClickable = false     // the whole row is the target
                isFocusable = false
            }
            column.addView(
                LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    minimumHeight = rowHeight
                    setPadding(padding, 0, padding, 0)
                    isClickable = true
                    addView(mark)
                    addView(TextView(context).apply {
                        text = option
                        setTextColor(ContextCompat.getColor(context, R.color.app_text_body))
                        setTextSize(TypedValue.COMPLEX_UNIT_PX, res.getDimension(R.dimen.app_text_size_lg))
                        setPadding(gap, 0, 0, 0)
                    })
                    setOnClickListener {
                        mark.isChecked = !mark.isChecked
                        if (mark.isChecked) now.add(option) else now.remove(option)
                        onChange(now.toSet())
                    }
                },
                ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT),
            )
        }
    }
}
