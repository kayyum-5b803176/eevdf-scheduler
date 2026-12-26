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
import android.view.WindowManager
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.widget.NestedScrollView
import com.eevdf.capabilities.designsystem.R
import com.eevdf.capabilities.designsystem.entities.Chrome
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
        OptionRows.addMarks(column, options, selected, onChange = onChange)
    }

    /**
     * [showMany] with a search field fixed at the top, under the drag handle and the same size as the Close button: typing narrows the rows to
     * the options that contain the text, and a clear button empties it. The sheet closes only with the Close button (not by a swipe or a
     * tap outside; Back still works), and it cannot be dragged, so the Close button always stays in view. A mark is kept when its row is hidden by the search, and [onChange] always gets the whole
     * chosen set. The sheet takes the look's surface, corner and colors (Material 2 keeps the stock sheet).
     */
    fun showManySearchable(
        context: Context,
        options: List<String>,
        selected: Set<String>,
        hint: String = "Search",
        onChange: (Set<String>) -> Unit,
    ): BottomSheetDialog {
        val look = Look(context).takeIf { it.spec.chrome != Chrome.PLAIN }
        val chosen = selected.toMutableSet()
        var query = ""
        lateinit var rowsView: LinearLayout
        fun render() {
            rowsView.removeAllViews()
            val shown = options.filter { it.contains(query, ignoreCase = true) }
            if (shown.isEmpty()) OptionRows.addNote(rowsView, "No match", look)
            OptionRows.addMarks(rowsView, shown, chosen.toSet(), look) { now ->
                chosen.clear()
                chosen.addAll(now)
                onChange(chosen.toSet())
            }
        }
        return present(context, look, header = { root, close ->
            addSearch(root, look, hint, close) { text -> query = text; render() }
        }, lockedOpen = true) { rows, _ -> rowsView = rows; render() }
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
     * Two choices in one sheet (7.77.3), each of ONE option: the rows of [first], a hairline, the rows of [second]. A tap applies at once
     * ([onChange] gets both choices) and the sheet stays open, so both can be set; Close, a swipe down, a tap outside or Back close it.
     */
    fun showTwoChoices(
        context: Context,
        first: List<String>,
        firstSelected: String,
        second: List<String>,
        secondSelected: String,
        onChange: (first: String, second: String) -> Unit,
    ) = present(context) { column, _ ->
        var one = firstSelected
        var two = secondSelected
        fun render() {
            column.removeAllViews()
            OptionRows.addTo(column, first, one) { picked -> one = picked; onChange(one, two); render() }
            column.addView(hairline(context))
            OptionRows.addTo(column, second, two) { picked -> two = picked; onChange(one, two); render() }
        }
        render()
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
            layoutParams = LinearLayout.LayoutParams(res.getDimensionPixelSize(R.dimen.app_option_action_width), res.getDimensionPixelSize(R.dimen.app_option_action_height)).apply { marginStart = gap }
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
                }, LinearLayout.LayoutParams(res.getDimensionPixelSize(R.dimen.app_option_value_width), ViewGroup.LayoutParams.WRAP_CONTENT))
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

    /**
     * The search field of [showManySearchable]: a bordered box with a search icon, the text and a clear button. It takes its height, text
     * size, corner and border width from the [close] button, so the two controls at the bottom of the sheet are the same size.
     */
    internal fun addSearch(root: LinearLayout, look: Look?, hint: String, close: MaterialButton, onQuery: (String) -> Unit): android.widget.EditText {
        val context = root.context
        val res = context.resources
        val padding = res.getDimensionPixelSize(R.dimen.app_card_padding_md)
        val gap = res.getDimensionPixelSize(R.dimen.app_spacing_md)
        val iconSize = res.getDimensionPixelSize(R.dimen.app_icon_sm)
        val text = look?.p?.text ?: ContextCompat.getColor(context, R.color.app_text_body)
        val muted = look?.p?.muted ?: ContextCompat.getColor(context, R.color.app_text_hint)
        val line = look?.p?.fieldLine ?: ContextCompat.getColor(context, R.color.divider)
        val fill = look?.p?.fieldFill ?: ContextCompat.getColor(context, R.color.app_white)

        val edit = android.widget.EditText(context).apply {
            this.hint = hint
            setSingleLine(true)
            background = null
            imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH
            setTextColor(text)
            setHintTextColor(muted)
            setTextSize(TypedValue.COMPLEX_UNIT_PX, close.textSize)
            setPadding(gap, 0, gap, 0)
        }
        val clear = android.widget.ImageView(context).apply {
            setImageResource(R.drawable.outline_close_24)
            imageTintList = ColorStateList.valueOf(muted)
            contentDescription = "Clear search"
            visibility = View.GONE
            setOnClickListener { edit.setText("") }
        }
        edit.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) {}
            override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: android.text.Editable?) {
                val q = s?.toString().orEmpty()
                clear.visibility = if (q.isEmpty()) View.GONE else View.VISIBLE
                onQuery(q)
            }
        })
        val box = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(gap, 0, gap, 0)
            background = GradientDrawable().apply {
                setColor(fill)
                setStroke(close.strokeWidth, line)
                cornerRadius = close.cornerRadius.toFloat()
            }
            addView(android.widget.ImageView(context).apply {
                setImageResource(R.drawable.ic_search_24)
                imageTintList = ColorStateList.valueOf(muted)
            }, LinearLayout.LayoutParams(iconSize, iconSize))
            addView(edit, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
            addView(clear, LinearLayout.LayoutParams(iconSize, iconSize))
        }
        root.addView(box, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, visibleHeight(close)).apply {
            setMargins(padding, 0, padding, res.getDimensionPixelSize(R.dimen.app_spacing_sm))
        })
        return edit
    }

    /** The height of a button's drawn shape: its view height less the transparent inset a Material button keeps above and below it. */
    internal fun visibleHeight(button: MaterialButton): Int {
        button.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
        return button.measuredHeight - button.insetTop - button.insetBottom
    }

    /** The Close button at the bottom of every option sheet, made apart so a sheet can take its size from it. */
    internal fun closeButton(context: Context, dialog: BottomSheetDialog, look: Look?): MaterialButton =
        MaterialButton(context, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
            text = "Close"
            setOnClickListener { dialog.dismiss() }
            if (look != null) {
                setTextColor(look.p.accent)
                strokeColor = ColorStateList.valueOf(look.p.accent)
                ThemedChrome.button(this, false, look)
            }
        }

    internal fun addClose(root: LinearLayout, close: MaterialButton) {
        val padding = root.context.resources.getDimensionPixelSize(R.dimen.app_card_padding_md)
        root.addView(
            close,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                setMargins(padding, padding, padding, 0)
            },
        )
    }

    /** A scroll area as tall as its rows, but never taller than [maxHeight]. */
    internal class CappedScroll(context: Context, private val maxHeight: Int) : NestedScrollView(context) {
        override fun onMeasure(widthSpec: Int, heightSpec: Int) {
            super.onMeasure(widthSpec, View.MeasureSpec.makeMeasureSpec(maxHeight, View.MeasureSpec.AT_MOST))
        }
    }

    /** The sheet's column: the look's surface with rounded top corners, and the drag handle at its top. Rows and controls are added below it. */
    internal fun sheetRoot(context: Context, look: Look?): LinearLayout {
        val res = context.resources
        val padding = res.getDimensionPixelSize(R.dimen.app_card_padding_md)
        val gap = res.getDimensionPixelSize(R.dimen.app_spacing_md)
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, gap, 0, padding)
            // Rounded top corners in the card colour.
            background = GradientDrawable().apply {
                setColor(look?.p?.surface ?: ContextCompat.getColor(context, R.color.cardBackground))
                val r = look?.spec?.cornerDp?.let { look.dp(it).toFloat() } ?: res.getDimension(R.dimen.app_card_corner_radius)
                cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
            }
        }
        root.addView(View(context).apply {
            background = GradientDrawable().apply {
                setColor(look?.p?.divider ?: ContextCompat.getColor(context, R.color.divider))
                cornerRadius = res.getDimension(R.dimen.app_sheet_handle_height)
            }
            layoutParams = LinearLayout.LayoutParams(res.getDimensionPixelSize(R.dimen.app_sheet_handle_width), res.getDimensionPixelSize(R.dimen.app_sheet_handle_height)).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                bottomMargin = padding
            }
        })

        return root
    }

    internal fun present(context: Context, addRows: (LinearLayout, BottomSheetDialog) -> Unit): BottomSheetDialog =
        present(context, null, null, false, addRows)

    /**
     * The sheet itself. [look] (null for the stock sheet) gives it the look's surface, corner, handle and Close button; [header] adds fixed
     * content between the drag handle and the scrolling rows (it gets the sheet's column and the Close button, to take its size from).
     * [lockedOpen] makes the Close button the only way out: no drag, so no swipe down and no sheet sliding off the Close button, and no tap outside (Back still closes it).
     */
    internal fun present(
        context: Context,
        look: Look?,
        header: ((LinearLayout, MaterialButton) -> Unit)?,
        lockedOpen: Boolean,
        addRows: (LinearLayout, BottomSheetDialog) -> Unit,
    ): BottomSheetDialog {
        val res = context.resources
        val padding = res.getDimensionPixelSize(R.dimen.app_card_padding_md)
        val gap = res.getDimensionPixelSize(R.dimen.app_spacing_md)
        val dialog = BottomSheetDialog(context)
        val close = closeButton(context, dialog, look)

        val root = sheetRoot(context, look)

        header?.invoke(root, close)
        val rows = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        addRows(rows, dialog)
        val scroll = CappedScroll(context, (res.displayMetrics.heightPixels * 0.6f).toInt())
        scroll.addView(rows)
        root.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        addClose(root, close)

        dialog.setContentView(root)
        // The dialog's own sheet container paints a background of its own; ours is the one to show.
        (root.parent as? View)?.setBackgroundColor(Color.TRANSPARENT)
        dialog.behavior.apply {
            skipCollapsed = true
            state = BottomSheetBehavior.STATE_EXPANDED
            if (lockedOpen) {
                // Not hideable alone still lets a drag settle at the short collapsed height, which slid Close out of view.
                isHideable = false
                isDraggable = false
            }
        }
        if (lockedOpen) dialog.setCanceledOnTouchOutside(false)
        // A field in the sheet lifts it above the keyboard.
        if (header != null) dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        dialog.show()
        return dialog
    }
}
