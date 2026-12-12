package com.eevdf.capabilities.designsystem.output

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.widget.NestedScrollView
import com.eevdf.capabilities.designsystem.R
import com.google.android.material.button.MaterialButton
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog

/**
 * The bottom-sheet form of [OptionDialog]: the same rows (a radio mark and the option's name, nothing else, no lines
 * between them), shown in a sheet that slides up from the bottom, the way [InfoSheet] does.
 *
 *     OptionSheet.show(context, listOf("sibling", "root"), selected = "sibling") { picked -> … }
 *
 * It has a drag handle, the options from the top and a Close button at the bottom — no title: the card behind says what
 * is being chosen. Tapping a row picks it and closes the sheet. The Close button, swiping down, tapping the dimmed area
 * or Back close it without a change. It is as tall as its rows and scrolls inside
 * itself when they do not fit. Like [InfoSheet] it is built in code: no layout file, no manifest entry.
 */
object OptionSheet {

    private const val HANDLE_WIDTH_DP = 32f
    private const val HANDLE_HEIGHT_DP = 4f

    fun show(
        context: Context,
        options: List<String>,
        selected: String?,
        onPick: (String) -> Unit,
        disabled: Map<String, String> = emptyMap(),
    ) = present(context) { column, dialog ->
        OptionRows.addTo(column, options, selected, disabled) { option ->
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
    ) = present(context) { column, dialog ->
        OptionRows.addMarks(column, options, selected, onChange)
    }

    /** One profile row of [showActions]. */
    class ActionRow(
        val name: String,
        /** The saved value, short ("411 × 842" or "not set"). */
        val detail: String,
        /** Draws the row's mark filled. */
        val marked: Boolean,
        val canRecord: Boolean,
        val canClear: Boolean,
        val onRecord: () -> Unit,
        val onClear: () -> Unit,
        /** False leaves out the radio mark (a row that is not a choice). */
        val showMark: Boolean = true,
        /** False leaves out the clear button (a row that can only be recorded). */
        val showClear: Boolean = true,
    )

    /** What [showActions] gives back: [refresh] redraws the open sheet from the current values. */
    class ActionSheetHandle internal constructor(private val render: () -> Unit) {
        fun refresh() = render()
    }

    /**
     * A sheet of named rows that each carry a record button and a clear button, under a few read-only lines. From the top:
     * the drag handle, [info] (label and value per line), a hairline, the [rows], and the Close button. It stays open after a
     * record or a clear and redraws itself, so the rows and the info always show the current values; call
     * [ActionSheetHandle.refresh] when they change by other means (for example the window is resized).
     */
    fun showActions(
        context: Context,
        info: () -> List<Pair<String, String>>,
        rows: () -> List<ActionRow>,
        onDismiss: () -> Unit = {},
    ): ActionSheetHandle {
        var render: () -> Unit = {}
        present(context) { column, dialog ->
            dialog.setOnDismissListener { onDismiss() }
            render = {
                column.removeAllViews()
                for ((label, value) in info()) addInfoLine(column, label, value)
                val actionRows = rows()
                if (actionRows.isNotEmpty()) column.addView(hairline(context))
                for (row in actionRows) addActionRow(column, row) { render() }
            }
            render()
        }
        return ActionSheetHandle { render() }
    }

    /**
     * Radio rows that choose ONE of [options] (tapping a row picks it and the sheet stays open), a hairline, then [rows] that
     * each carry a record button (and a clear button unless the row hides it). Redraws itself after every pick, record or
     * clear; [ActionSheetHandle.refresh] redraws it when values change by other means (for example after coming back from a
     * calibration screen).
     */
    fun showChoiceActions(
        context: Context,
        options: List<String>,
        selected: () -> String?,
        onPick: (String) -> Unit,
        rows: () -> List<ActionRow>,
        onDismiss: () -> Unit = {},
    ): ActionSheetHandle {
        var render: () -> Unit = {}
        present(context) { column, dialog ->
            dialog.setOnDismissListener { onDismiss() }
            render = {
                column.removeAllViews()
                OptionRows.addTo(column, options, selected()) { picked -> onPick(picked); render() }
                column.addView(hairline(context))
                for (row in rows()) addActionRow(column, row) { render() }
            }
            render()
        }
        return ActionSheetHandle { render() }
    }

    /**
     * A small sheet for one status: a line (label left, value right in monospace), a short note under it, and, when
     * [buttonLabel] is given, an outlined button that closes the sheet and runs [onButton].
     */
    fun showStatus(
        context: Context,
        label: String,
        value: String,
        note: String,
        buttonLabel: String? = null,
        onButton: () -> Unit = {},
    ) = present(context) { column, dialog ->
        val res = context.resources
        val padding = res.getDimensionPixelSize(R.dimen.app_card_padding_md)
        addInfoLine(column, label, value)
        column.addView(
            TextView(context).apply {
                text = note
                setTextColor(ContextCompat.getColor(context, R.color.app_text_body))
                setTextSize(TypedValue.COMPLEX_UNIT_PX, res.getDimension(R.dimen.app_text_size_sm))
                setPadding(padding, res.getDimensionPixelSize(R.dimen.app_spacing_sm), padding, res.getDimensionPixelSize(R.dimen.app_spacing_sm))
            },
            ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT),
        )
        if (buttonLabel != null) {
            column.addView(
                MaterialButton(context, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
                    text = buttonLabel
                    setOnClickListener { dialog.dismiss(); onButton() }
                },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    setMargins(padding, padding / 2, padding, 0)
                },
            )
        }
    }

    private fun addInfoLine(column: LinearLayout, label: String, value: String) {
        val context = column.context
        val res = context.resources
        val padding = res.getDimensionPixelSize(R.dimen.app_card_padding_md)
        val vertical = res.getDimensionPixelSize(R.dimen.app_spacing_sm)
        column.addView(
            LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(padding, vertical, padding, vertical)
                addView(TextView(context).apply {
                    text = label
                    setTextColor(ContextCompat.getColor(context, R.color.app_text_body))
                    setTextSize(TypedValue.COMPLEX_UNIT_PX, res.getDimension(R.dimen.app_text_size_sm))
                }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                addView(TextView(context).apply {
                    text = value
                    typeface = Typeface.MONOSPACE
                    setTextColor(ContextCompat.getColor(context, R.color.app_text_title))
                    setTextSize(TypedValue.COMPLEX_UNIT_PX, res.getDimension(R.dimen.app_text_size_sm))
                })
            },
            ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT),
        )
    }

    private fun hairline(context: Context): View {
        val res = context.resources
        val padding = res.getDimensionPixelSize(R.dimen.app_card_padding_md)
        return View(context).apply {
            setBackgroundColor(ContextCompat.getColor(context, R.color.divider))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, res.getDimensionPixelSize(R.dimen.app_divider)).apply {
                setMargins(padding, res.getDimensionPixelSize(R.dimen.app_spacing_sm), padding, res.getDimensionPixelSize(R.dimen.app_spacing_sm))
            }
        }
    }

    private fun addActionRow(column: LinearLayout, row: ActionRow, redraw: () -> Unit) {
        val context = column.context
        val res = context.resources
        val density = res.displayMetrics.density
        val padding = res.getDimensionPixelSize(R.dimen.app_card_padding_md)
        val gap = res.getDimensionPixelSize(R.dimen.app_spacing_md)

        fun button(icon: Int, enabled: Boolean, description: String, action: () -> Unit) = ImageButton(context).apply {
            setImageResource(icon)
            imageTintList = ColorStateList.valueOf(ContextCompat.getColor(context, R.color.app_text_title))
            background = ContextCompat.getDrawable(context, R.drawable.bg_skeleton_icon_button)
            contentDescription = description
            isEnabled = enabled
            alpha = if (enabled) 1f else 0.3f
            setOnClickListener { action(); redraw() }
            layoutParams = LinearLayout.LayoutParams((40f * density).toInt(), (36f * density).toInt()).apply { marginStart = gap }
        }

        column.addView(
            LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = OptionRows.rowHeight(context)
                setPadding(padding, 0, padding, 0)
                if (row.showMark) addView(RadioButton(context).apply { isChecked = row.marked; isClickable = false; isFocusable = false })
                addView(TextView(context).apply {
                    text = row.name
                    setTextColor(ContextCompat.getColor(context, R.color.app_text_body))
                    setTextSize(TypedValue.COMPLEX_UNIT_PX, res.getDimension(R.dimen.app_text_size_lg))
                    setPadding(if (row.showMark) gap else 0, 0, 0, 0)
                }, LinearLayout.LayoutParams((96f * density).toInt(), ViewGroup.LayoutParams.WRAP_CONTENT))
                addView(TextView(context).apply {
                    text = row.detail
                    typeface = Typeface.MONOSPACE
                    setTextColor(ContextCompat.getColor(context, R.color.app_text_body))
                    setTextSize(TypedValue.COMPLEX_UNIT_PX, res.getDimension(R.dimen.app_text_size_sm))
                }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                addView(button(R.drawable.outline_target_24, row.canRecord, "record ${row.name}", row.onRecord))
                if (row.showClear) addView(button(R.drawable.outline_delete_24, row.canClear, "clear ${row.name}", row.onClear))
            },
            ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT),
        )
    }

    /** The Close button at the bottom of every option sheet. It sits outside the scrolling rows, so it stays put. */
    private fun addClose(root: LinearLayout, dialog: BottomSheetDialog) {
        val context = root.context
        val padding = context.resources.getDimensionPixelSize(R.dimen.app_card_padding_md)
        root.addView(
            MaterialButton(context, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
                text = "Close"
                setOnClickListener { dialog.dismiss() }
            },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                setMargins(padding, padding, padding, 0)
            },
        )
    }

    /** A scroll area as tall as its rows, but never taller than [maxHeight]. */
    private class CappedScroll(context: Context, private val maxHeight: Int) : NestedScrollView(context) {
        override fun onMeasure(widthSpec: Int, heightSpec: Int) {
            super.onMeasure(widthSpec, View.MeasureSpec.makeMeasureSpec(maxHeight, View.MeasureSpec.AT_MOST))
        }
    }

    internal fun present(context: Context, addRows: (LinearLayout, BottomSheetDialog) -> Unit): BottomSheetDialog {
        val res = context.resources
        val density = res.displayMetrics.density
        val padding = res.getDimensionPixelSize(R.dimen.app_card_padding_md)
        val gap = res.getDimensionPixelSize(R.dimen.app_spacing_md)
        val dialog = BottomSheetDialog(context)

        // Drag handle, then the rows (the only part that scrolls), then the Close button (fixed).
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, gap, 0, padding)
            // Rounded top corners in the card colour.
            background = GradientDrawable().apply {
                setColor(ContextCompat.getColor(context, R.color.cardBackground))
                val r = res.getDimension(R.dimen.app_card_corner_radius)
                cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
            }
        }
        root.addView(View(context).apply {
            background = GradientDrawable().apply {
                setColor(ContextCompat.getColor(context, R.color.divider))
                cornerRadius = HANDLE_HEIGHT_DP * density
            }
            layoutParams = LinearLayout.LayoutParams((HANDLE_WIDTH_DP * density).toInt(), (HANDLE_HEIGHT_DP * density).toInt()).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                bottomMargin = padding
            }
        })

        val rows = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        addRows(rows, dialog)
        val scroll = CappedScroll(context, (res.displayMetrics.heightPixels * 0.6f).toInt())
        scroll.addView(rows)
        root.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        addClose(root, dialog)

        dialog.setContentView(root)
        // The dialog's own sheet container paints a background of its own; ours is the one to show.
        (root.parent as? View)?.setBackgroundColor(Color.TRANSPARENT)
        dialog.behavior.apply {
            skipCollapsed = true
            state = BottomSheetBehavior.STATE_EXPANDED
        }
        dialog.show()
        return dialog
    }
}
