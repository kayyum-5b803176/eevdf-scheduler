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
        disabled: Map<String, String> = emptyMap(),
    ) {
        val res = context.resources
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
                    LinearLayout.LayoutParams(res.getDimensionPixelSize(R.dimen.app_row_min_height), res.getDimensionPixelSize(R.dimen.app_row_min_height)),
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
        OptionRows.addTo(column, options, selected, disabled) { option ->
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
 * no lines between rows. Every row is as tall as a standard single-line list item (what the rows of an AlertDialog's
 * list use), so the spacing is the one the dialogs they replace had. The whole row is the tap target. Nothing else is
 * ever on a row.
 */
internal object OptionRows {

    /**
     * Rows for choosing ONE: tapping a row calls [onPick] with that option. An option in [disabled] (option → reason) is
     * shown greyed with its reason in brackets and cannot be tapped.
     */
    fun addTo(
        column: LinearLayout, options: List<String>, selected: String?,
        disabled: Map<String, String> = emptyMap(), onPick: (String) -> Unit,
    ) {
        for (option in options) {
            val reason = disabled[option]
            if (reason == null) addRow(column, option, option == selected) { onPick(option) }
            else addRow(column, "$option ($reason)", false, enabled = false) { }
        }
    }

    /**
     * Rows for choosing SEVERAL: tapping a row flips that option's mark and calls [onChange] with the whole new set at
     * once — there is no Save to press. [selected] is read once; the rows keep their own state after that.
     */
    fun addMarks(column: LinearLayout, options: List<String>, selected: Set<String>, look: Look? = null, onChange: (Set<String>) -> Unit) {
        val now = selected.toMutableSet()
        for (option in options) {
            addRow(column, option, option in now, look = look) { mark ->
                mark.isChecked = !mark.isChecked
                if (mark.isChecked) now.add(option) else now.remove(option)
                onChange(now.toSet())
            }
        }
    }

    private fun addRow(column: LinearLayout, label: String, checked: Boolean, enabled: Boolean = true, look: Look? = null, onTap: (RadioButton) -> Unit) {
        column.addView(rowView(column.context, label, checked, enabled, look, onTap), ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    /** One option row: a radio mark and the name, the whole row the tap target. */
    fun rowView(context: Context, label: String, checked: Boolean, enabled: Boolean = true, look: Look? = null, onTap: (RadioButton) -> Unit): View {
        val res = context.resources
        val padding = res.getDimensionPixelSize(R.dimen.app_card_padding_md)
        val gap = res.getDimensionPixelSize(R.dimen.app_spacing_md)
        val mark = RadioButton(context).apply {
            isChecked = checked
            isClickable = false     // the whole row is the target
            isFocusable = false
            if (look != null) buttonTintList = ColorStateList(
                arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()), intArrayOf(look.p.accent, look.p.muted),
            )
        }
        return LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = rowHeight(context)
            setPadding(padding, 0, padding, 0)
            isClickable = enabled
            alpha = if (enabled) 1f else 0.4f
            addView(mark)
            addView(TextView(context).apply {
                text = label
                setTextColor(look?.p?.text ?: ContextCompat.getColor(context, R.color.app_text_body))
                setTextSize(TypedValue.COMPLEX_UNIT_PX, res.getDimension(R.dimen.app_text_size_lg))
                setPadding(gap, 0, 0, 0)
            })
            setOnClickListener { onTap(mark) }
        }
    }

    /** A line of muted text where the rows would be (for a search with no match). */
    fun addNote(column: LinearLayout, text: String, look: Look? = null) {
        val context = column.context
        val res = context.resources
        column.addView(
            TextView(context).apply {
                this.text = text
                setTextColor(look?.p?.muted ?: ContextCompat.getColor(context, R.color.app_text_hint))
                setTextSize(TypedValue.COMPLEX_UNIT_PX, res.getDimension(R.dimen.app_text_size_md))
                setPadding(res.getDimensionPixelSize(R.dimen.app_card_padding_md), res.getDimensionPixelSize(R.dimen.app_spacing_md), 0, res.getDimensionPixelSize(R.dimen.app_spacing_md))
            },
            ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT),
        )
    }

    /** The height of a standard single-line list item in the current theme (48dp unless the theme says otherwise). */
    fun rowHeight(context: Context): Int {
        val res = context.resources
        val value = TypedValue()
        return if (context.theme.resolveAttribute(androidx.appcompat.R.attr.listPreferredItemHeightSmall, value, true))
            TypedValue.complexToDimensionPixelSize(value.data, res.displayMetrics)
        else res.getDimensionPixelSize(R.dimen.app_row_min_height)
    }
}
