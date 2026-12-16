package com.eevdf.capabilities.designsystem.output

import android.content.Context
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.util.TypedValue
import android.view.LayoutInflater
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.eevdf.capabilities.designsystem.R
import com.eevdf.capabilities.designsystem.screens.RowTone
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.button.MaterialButton
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.google.android.material.slider.Slider
import com.google.android.material.switchmaterial.SwitchMaterial
import com.google.android.material.textfield.TextInputLayout

/**
 * A bottom sheet whose content is described in code, one call per row, the way [OptionSheet] is: the drag handle, the rows
 * (the only part that scrolls) and a Close button that stays put. It is for a few related settings opened from an icon.
 *
 *     FormSheet.show(context) {
 *         title("Sleep")
 *         field("Sleep for", text, hint = "e.g. 30m, 2h", check = { checkDuration(it) }) { text = it }
 *     }
 *
 * Rows that change what else the sheet should show ([switch], [radios], [chips]) redraw the whole sheet after they report
 * the change, so the content block is run again and must read the current values, not capture old ones. Typing in a [field]
 * never redraws (the cursor would jump); it checks the text as you type, shows the problem under the field, and reports
 * every edit, valid or not, so the caller keeps what was typed and decides at Save whether it is acceptable.
 */
object FormSheet {

    /** What [show] gives back: [refresh] runs the content block again (use when values change by other means). */
    class Handle internal constructor(private val redraw: () -> Unit, private val dialog: BottomSheetDialog) {
        fun refresh() = redraw()
        fun dismiss() = dialog.dismiss()
    }

    /** The rows of one sheet. */
    class Form internal constructor(private val column: LinearLayout, private val redraw: () -> Unit) {
        private val context: Context get() = column.context
        private val res get() = context.resources
        private val padding get() = res.getDimensionPixelSize(R.dimen.app_card_padding_md)
        private val small get() = res.getDimensionPixelSize(R.dimen.app_spacing_sm)

        private fun add(view: android.view.View, topMargin: Int = 0) {
            column.addView(view, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                this.topMargin = topMargin
            })
        }

        private fun text(value: String, sizeRes: Int, colorRes: Int, bold: Boolean = false, mono: Boolean = false) = TextView(context).apply {
            text = value
            setTextColor(ContextCompat.getColor(context, colorRes))
            setTextSize(TypedValue.COMPLEX_UNIT_PX, res.getDimension(sizeRes))
            if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD)
            if (mono) typeface = android.graphics.Typeface.MONOSPACE
        }

        /** The sheet's heading. */
        fun title(value: String) = add(text(value, R.dimen.app_text_size_lg, R.color.app_text_title, bold = true).apply { setPadding(padding, 0, padding, small) })

        /** A paragraph of explanation. */
        fun note(value: String, tone: RowTone = RowTone.NONE) =
            add(text(value, R.dimen.app_text_size_sm, R.color.app_text_body).apply { text = ToneColors.mark(context, value, tone, anywhere = true); setPadding(padding, small, padding, small) })

        /** A small caption above the next row. */
        fun label(value: String) = add(text(value, R.dimen.app_text_size_sm, R.color.app_text_label).apply { setPadding(padding, small * 2, padding, 0) })

        /** A read-only line: [label] left, [value] right in monospace. */
        fun line(label: String, value: String, tone: RowTone = RowTone.NONE) {
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(padding, small, padding, small)
            }
            // The tone colours the status mark wherever it is: the label's when the label starts with one, otherwise the value's.
            val markInLabel = label.any { it == '●' || it == '○' }
            row.addView(
                text(label, R.dimen.app_text_size_sm, R.color.app_text_body).apply { if (markInLabel) text = ToneColors.mark(context, label, tone, anywhere = true) },
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
            )
            row.addView(text(value, R.dimen.app_text_size_sm, R.color.app_text_title, mono = true).apply { if (!markInLabel) text = ToneColors.mark(context, value, tone, anywhere = true) })
            add(row)
        }

        /** A thin line between groups of rows. */
        fun hairline() {
            val line = android.view.View(context).apply { setBackgroundColor(ContextCompat.getColor(context, R.color.divider)) }
            column.addView(line, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, res.getDimensionPixelSize(R.dimen.app_divider)).apply {
                setMargins(padding, small, padding, small)
            })
        }

        /** A labelled switch. The sheet redraws after [onChange]. */
        fun switch(label: String, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = android.view.Gravity.CENTER_VERTICAL
                setPadding(padding, small, padding, small)
            }
            row.addView(text(label, R.dimen.app_text_size_lg, R.color.app_text_body), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            row.addView(SwitchMaterial(context).apply {
                isChecked = checked
                isEnabled = enabled
                setOnCheckedChangeListener { _, now -> onChange(now); redraw() }
            })
            add(row)
        }

        /** Radio rows choosing one of [options]; an option in [disabled] (option → reason) is greyed. The sheet redraws after [onPick]. */
        fun radios(options: List<String>, selected: String?, disabled: Map<String, String> = emptyMap(), onPick: (String) -> Unit) {
            OptionRows.addTo(column, options, selected, disabled) { picked -> onPick(picked); redraw() }
        }

        /** Tick rows for any number of [options]; the sheet redraws after each tap. */
        fun chips(options: List<String>, selected: Set<String>, onToggle: (String, Boolean) -> Unit) {
            val group = ChipGroup(context).apply { setPadding(padding, small, padding, small) }
            for (option in options) {
                group.addView(Chip(context).apply {
                    text = option
                    isCheckable = true
                    isChecked = option in selected
                    setOnCheckedChangeListener { _, now -> onToggle(option, now); redraw() }
                })
            }
            add(group)
        }

        /** A slider over [min]..[max] whose caption shows the value. Does not redraw while dragging. */
        fun slider(label: String, min: Int, max: Int, value: Int, enabled: Boolean = true, onChange: (Int) -> Unit) {
            val caption = text("$label: $value", R.dimen.app_text_size_sm, R.color.app_text_body).apply { setPadding(padding, small, padding, 0) }
            add(caption)
            add(Slider(context).apply {
                valueFrom = min.toFloat()
                valueTo = max.toFloat()
                stepSize = 1f
                this.value = value.coerceIn(min, max).toFloat()
                isEnabled = enabled
                alpha = if (enabled) 1f else 0.38f
                addOnChangeListener { _, v, fromUser ->
                    if (!fromUser) return@addOnChangeListener
                    caption.text = "$label: ${v.toInt()}"
                    onChange(v.toInt())
                }
            })
        }

        /**
         * A one-line text field. As you type it runs [check] (a problem to show in red, or null when fine) and [preview] (a
         * quiet line such as "1h 30m", shown when there is no problem), then reports the text to [onText]. [numeric] brings up
         * the number keyboard; [multiline] makes it a few lines tall.
         */
        fun field(
            label: String,
            value: String,
            hint: String = "",
            numeric: Boolean = false,
            multiline: Boolean = false,
            check: (String) -> String? = { null },
            preview: (String) -> String? = { null },
            onText: (String) -> Unit,
        ) {
            val fragment = LayoutInflater.from(context).inflate(R.layout.view_form_field, column, false)
            val layout = fragment.findViewById<TextInputLayout>(R.id.formFieldLayout)
            val edit = fragment.findViewById<EditText>(R.id.formFieldEdit)
            layout.hint = label
            edit.hint = hint
            if (numeric) edit.inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
            if (multiline) {
                edit.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
                edit.setSingleLine(false)
                edit.minLines = 3
                edit.maxLines = 6
            }
            fun show(text: String) {
                val problem = check(text)
                if (problem != null) {
                    layout.error = problem
                    layout.helperText = null
                } else {
                    layout.error = null
                    layout.helperText = preview(text)
                }
            }
            edit.setText(value)
            if (value.isNotEmpty()) show(value)
            edit.addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) {}
                override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: Editable?) {
                    val text = s?.toString().orEmpty()
                    show(text)
                    onText(text)
                }
            })
            column.addView(fragment, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                setMargins(padding, small, padding, 0)
            })
        }

        /** An outlined button; it does not redraw the sheet (call [refresh] from [onClick] if its result changes what is shown). */
        fun button(label: String, onClick: () -> Unit) {
            val button = MaterialButton(context, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
                text = label
                setOnClickListener { onClick() }
            }
            column.addView(button, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                setMargins(padding, small, padding, 0)
            })
        }

        /** Runs the content block again now. */
        fun refresh() = redraw()
    }

    /** Opens the sheet; [content] draws its rows and runs again on every redraw. [onDismiss] runs when it closes. */
    fun show(context: Context, onDismiss: () -> Unit = {}, content: Form.() -> Unit): Handle {
        var redraw: () -> Unit = {}
        val dialog = OptionSheet.present(context) { column, dialog ->
            dialog.setOnDismissListener { onDismiss() }
            val form = Form(column) { redraw() }
            redraw = {
                column.removeAllViews()
                form.content()
            }
            redraw()
        }
        // The sheet rises above the keyboard instead of being covered by it.
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        return Handle({ redraw() }, dialog)
    }
}
