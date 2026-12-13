package com.eevdf.capabilities.designsystem.output

import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.NumberPicker
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.eevdf.capabilities.designsystem.R
import com.eevdf.capabilities.designsystem.entities.CardPalette
import com.eevdf.capabilities.designsystem.entities.CardPalettes
import com.eevdf.capabilities.designsystem.entities.CardThemeSpec
import com.eevdf.capabilities.designsystem.entities.CardThemes
import com.eevdf.capabilities.designsystem.entities.DurationControl
import com.eevdf.capabilities.designsystem.entities.DurationLayout
import com.eevdf.capabilities.designsystem.entities.EntryControl
import com.eevdf.capabilities.designsystem.entities.Hms
import com.eevdf.capabilities.designsystem.entities.NumberControl
import com.eevdf.capabilities.designsystem.entities.NumberLayout
import com.eevdf.capabilities.designsystem.entities.TextFieldLayout
import com.eevdf.capabilities.designsystem.entities.ToggleLayout
import com.google.android.material.switchmaterial.SwitchMaterial
import com.google.android.material.textfield.TextInputLayout
import kotlin.math.roundToInt

/** The saved theme's arrangement table and palette, plus the unit conversions the themed views share. */
internal class Look(val context: Context) {
    val spec: CardThemeSpec = CardThemes.spec(CardThemePrefs.get(context))
    val p: CardPalette = CardPalettes.of(spec.theme, ThemedInputs.isNight(context))
    fun dp(v: Int): Int = (v * context.resources.displayMetrics.density).roundToInt()
}

/**
 * Draws the input components (a text field, a number, a time, an on/off control) the way the chosen theme arranges them. The
 * Material theme keeps the app's own outlined, floating-label fields and Material switch; the others build their own: a label
 * beside the field or above it, a suffix group, steppers, an icon prefix, a wheel, an ON/OFF pill.
 *
 * Every function returns a view and wires the control it was given; none of them knows about cards.
 */
internal object ThemedInputs {

    private const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
    private const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
    private const val WHITE = 0xFFFFFFFF.toInt()
    private const val ERROR_RED = 0xFFB3261E.toInt()

    fun isNight(ctx: Context): Boolean =
        (ctx.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES

    private fun lp(w: Int, h: Int, weight: Float = 0f) = LinearLayout.LayoutParams(w, h, weight)

    // ── Small parts ───────────────────────────────────────────────────────────

    private enum class Box { OUTLINE, OUTLINE_LEFT, OUTLINE_MIDDLE, ADDON_MIDDLE, ADDON_RIGHT, UNDERLINE, SHADOW, CHIP, NONE }

    /** Keeps what a field shows and what code writes apart: [write] never reports an edit. */
    private class Typed(val edit: EditText) {
        private var writing = false
        private var listener: ((String) -> Unit)? = null

        init {
            edit.addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) {}
                override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: Editable?) { if (!writing) listener?.invoke(s?.toString().orEmpty()) }
            })
        }

        fun onEdit(l: (String) -> Unit) { listener = l }

        fun write(value: String) {
            writing = true
            if (edit.text?.toString() != value) edit.setText(value)
            writing = false
        }
    }

    private fun box(look: Look, kind: Box): Drawable? {
        val p = look.p
        val r = look.dp(4).toFloat()
        return when (kind) {
            Box.OUTLINE -> GradientDrawable().apply { setColor(p.fieldFill); setStroke(look.dp(1), p.fieldLine); cornerRadius = r }
            Box.OUTLINE_LEFT -> GradientDrawable().apply {
                setColor(p.fieldFill); setStroke(look.dp(1), p.fieldLine)
                cornerRadii = floatArrayOf(r, r, 0f, 0f, 0f, 0f, r, r)
            }
            Box.OUTLINE_MIDDLE -> GradientDrawable().apply { setColor(p.fieldFill); setStroke(look.dp(1), p.fieldLine) }
            Box.ADDON_MIDDLE -> GradientDrawable().apply { setColor(p.addon); setStroke(look.dp(1), p.fieldLine) }
            Box.ADDON_RIGHT -> GradientDrawable().apply {
                setColor(p.addon); setStroke(look.dp(1), p.fieldLine)
                cornerRadii = floatArrayOf(0f, 0f, r, r, r, r, 0f, 0f)
            }
            Box.UNDERLINE -> {
                val fill = GradientDrawable().apply { setColor(p.fieldFill) }
                val line = GradientDrawable().apply { setColor(p.fieldLine) }
                LayerDrawable(arrayOf<Drawable>(fill, line)).apply {
                    setLayerGravity(1, Gravity.BOTTOM or Gravity.FILL_HORIZONTAL)
                    setLayerHeight(1, look.dp(1))
                }
            }
            Box.SHADOW -> GradientDrawable().apply { setColor(p.fieldFill); setStroke(look.dp(1), p.fieldLine); cornerRadius = r }
            Box.CHIP -> GradientDrawable().apply { setColor(p.fieldFill); cornerRadius = look.dp(6).toFloat() }
            Box.NONE -> null
        }
    }

    private fun editText(look: Look, numeric: Boolean, kind: Box, align: Int = Gravity.START): EditText = EditText(look.context).apply {
        inputType = if (numeric) InputType.TYPE_CLASS_NUMBER else InputType.TYPE_CLASS_TEXT
        setSingleLine(true)
        setTextColor(look.p.text)
        setHintTextColor(look.p.muted)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        gravity = align or Gravity.CENTER_VERTICAL
        background = box(look, kind)
        setPadding(look.dp(10), look.dp(8), look.dp(10), look.dp(8))
    }

    private fun label(look: Look, text: String, muted: Boolean = false): TextView = TextView(look.context).apply {
        this.text = text
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        setTextColor(if (muted) look.p.muted else look.p.text)
    }

    private fun errorLine(look: Look): TextView = TextView(look.context).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        setTextColor(ERROR_RED)
        visibility = View.GONE
        setPadding(0, look.dp(2), 0, 0)
    }

    private fun showErrorOn(view: TextView): (String?) -> Unit = { message ->
        view.text = message.orEmpty()
        view.visibility = if (message.isNullOrEmpty()) View.GONE else View.VISIBLE
    }

    private fun column(look: Look, content: View, error: TextView): View = LinearLayout(look.context).apply {
        orientation = LinearLayout.VERTICAL
        addView(content, lp(MATCH, WRAP))
        addView(error, lp(MATCH, WRAP))
    }

    private fun addon(look: Look, text: String, kind: Box): TextView = TextView(look.context).apply {
        this.text = text
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        setTextColor(look.p.muted)
        gravity = Gravity.CENTER
        background = box(look, kind)
        setPadding(look.dp(10), 0, look.dp(10), 0)
    }

    private fun iconView(look: Look, res: Int): ImageView = ImageView(look.context).apply {
        setImageResource(res)
        imageTintList = ColorStateList.valueOf(look.p.muted)
        layoutParams = lp(look.dp(20), look.dp(20)).apply { marginEnd = look.dp(8) }
    }

    /** A "−" or "+" the finger can hit. */
    private fun stepButton(look: Look, symbol: String, widthDp: Int, onClick: () -> Unit): TextView = TextView(look.context).apply {
        text = symbol
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
        setTextColor(look.p.text)
        gravity = Gravity.CENTER
        isClickable = true
        minHeight = look.dp(36)
        layoutParams = lp(look.dp(widthDp), MATCH)
        setOnClickListener { onClick() }
    }

    // ── Text, number: one arrangement function for both ───────────────────────

    private enum class Arrange { LEFT_GROUP, ABOVE_UNDERLINE, ABOVE_SHADOW, VALUE_RIGHT }

    private class Built(val view: View, val edit: EditText)

    /**
     * Label and field laid out as [arrange] says. [unit] is a suffix ("%"); [onStep] adds a −/+ pair (steps a number). [iconRes]
     * is the prefix icon some arrangements draw.
     */
    private fun field(
        look: Look, arrange: Arrange, hint: String, numeric: Boolean, unit: String?, onStep: ((Int) -> Unit)?, iconRes: Int,
    ): Built {
        val ctx = look.context
        return when (arrange) {
            Arrange.LEFT_GROUP -> {
                val edit = editText(look, numeric, if (unit != null) Box.OUTLINE_LEFT else Box.OUTLINE)
                val group = LinearLayout(ctx).apply {
                    orientation = LinearLayout.HORIZONTAL
                    addView(edit, lp(0, WRAP, 1f))
                    if (unit != null) addView(addon(look, unit, Box.ADDON_RIGHT).apply { layoutParams = lp(WRAP, MATCH).apply { marginStart = -look.dp(1) } })
                }
                val row = LinearLayout(ctx).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    addView(label(look, hint), lp(0, WRAP, 0.34f))
                    addView(group, lp(0, WRAP, 0.66f))
                }
                Built(row, edit)
            }
            Arrange.ABOVE_UNDERLINE -> {
                val edit = editText(look, numeric, Box.UNDERLINE)
                val line = LinearLayout(ctx).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    background = box(look, Box.UNDERLINE)
                    addView(edit.apply { background = null }, lp(0, WRAP, 1f))
                    if (onStep != null) {
                        addView(stepButton(look, "−", 36) { onStep(-1) })
                        addView(stepButton(look, "+", 36) { onStep(1) })
                    }
                }
                val col = LinearLayout(ctx).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(label(look, if (unit != null) "$hint $unit" else hint, muted = true), lp(MATCH, WRAP).apply { bottomMargin = look.dp(4) })
                    addView(line, lp(MATCH, WRAP))
                }
                Built(col, edit)
            }
            Arrange.ABOVE_SHADOW -> {
                val edit = editText(look, numeric, Box.NONE)
                val shell = LinearLayout(ctx).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    background = box(look, Box.SHADOW)
                    elevation = look.dp(2).toFloat()
                    setPadding(look.dp(10), 0, 0, 0)
                    addView(iconView(look, iconRes))
                    addView(edit, lp(0, WRAP, 1f))
                }
                val col = LinearLayout(ctx).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(label(look, hint), lp(MATCH, WRAP).apply { bottomMargin = look.dp(4) })
                    addView(shell, lp(MATCH, WRAP))
                }
                Built(col, edit)
            }
            Arrange.VALUE_RIGHT -> {
                val edit = editText(look, numeric, Box.NONE, Gravity.END)
                val row = LinearLayout(ctx).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    addView(label(look, hint).apply { setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f) }, lp(0, WRAP, if (onStep != null) 1f else 0.4f))
                    if (onStep != null) {
                        addView(edit.apply { minWidth = look.dp(48) }, lp(WRAP, WRAP))
                        if (unit != null) addView(label(look, unit, muted = true).apply { setPadding(0, 0, look.dp(8), 0) })
                        addView(segmented(look, onStep))
                    } else {
                        addView(edit, lp(0, WRAP, 0.6f))
                    }
                }
                Built(row, edit)
            }
        }
    }

    /** The iOS-style "− | +" pair in one rounded chip. */
    private fun segmented(look: Look, onStep: (Int) -> Unit): View = LinearLayout(look.context).apply {
        orientation = LinearLayout.HORIZONTAL
        background = box(look, Box.CHIP)
        addView(stepButton(look, "−", 40) { onStep(-1) })
        addView(View(look.context).apply { setBackgroundColor(look.p.divider); layoutParams = lp(look.dp(1), look.dp(20)).apply { gravity = Gravity.CENTER_VERTICAL } })
        addView(stepButton(look, "+", 40) { onStep(1) })
    }

    private fun arrangeFor(layout: TextFieldLayout): Arrange = when (layout) {
        TextFieldLayout.LABEL_LEFT -> Arrange.LEFT_GROUP
        TextFieldLayout.LABEL_ABOVE_FILLED -> Arrange.ABOVE_UNDERLINE
        TextFieldLayout.LABEL_ABOVE_ICON -> Arrange.ABOVE_SHADOW
        TextFieldLayout.LABEL_LEFT_VALUE_RIGHT -> Arrange.VALUE_RIGHT
        TextFieldLayout.FLOATING_OUTLINE -> Arrange.LEFT_GROUP   // not used: the outlined form is built from XML
    }

    private fun arrangeFor(layout: NumberLayout): Arrange = when (layout) {
        NumberLayout.SUFFIX_GROUP -> Arrange.LEFT_GROUP
        NumberLayout.STEPPER -> Arrange.ABOVE_UNDERLINE
        NumberLayout.ICON_PREFIX -> Arrange.ABOVE_SHADOW
        NumberLayout.VALUE_STEPPER -> Arrange.VALUE_RIGHT
        NumberLayout.FLOATING_OUTLINE -> Arrange.LEFT_GROUP   // not used
    }

    /** The app's own outlined, floating-label field, from XML (the outlined style only applies reliably that way). */
    private fun outlined(look: Look, hint: String, numeric: Boolean, unit: String?): Triple<View, Typed, TextInputLayout> {
        val fragment = LayoutInflater.from(look.context).inflate(R.layout.view_form_field, null, false)
        val layout = fragment.findViewById<TextInputLayout>(R.id.formFieldLayout)
        val edit = fragment.findViewById<EditText>(R.id.formFieldEdit)
        layout.hint = hint
        if (unit != null) layout.suffixText = unit
        if (numeric) edit.inputType = InputType.TYPE_CLASS_NUMBER
        fragment.layoutParams = LinearLayout.LayoutParams(MATCH, WRAP)
        return Triple(fragment, Typed(edit), layout)
    }

    // ── A one-line text field ─────────────────────────────────────────────────

    fun entry(look: Look, hint: String, control: EntryControl): View {
        if (look.spec.text == TextFieldLayout.FLOATING_OUTLINE) {
            val (view, typed, layout) = outlined(look, hint, numeric = false, unit = null)
            typed.write(control.text)
            typed.onEdit { control.edited(it) }
            control.write = { typed.write(it) }
            control.showError = { message -> layout.error = message }
            control.takeFocus = { typed.edit.requestFocus() }
            return view
        }
        val built = field(look, arrangeFor(look.spec.text), hint, false, null, null, R.drawable.outline_notes_24)
        val typed = Typed(built.edit)
        typed.write(control.text)
        typed.onEdit { control.edited(it) }
        val error = errorLine(look)
        control.write = { typed.write(it) }
        control.showError = showErrorOn(error)
        control.takeFocus = { built.edit.requestFocus() }
        return column(look, built.view, error)
    }

    // ── A number ──────────────────────────────────────────────────────────────

    fun number(look: Look, hint: String, unit: String?, control: NumberControl): View {
        if (look.spec.number == NumberLayout.FLOATING_OUTLINE) {
            val (view, typed, layout) = outlined(look, hint, numeric = true, unit = unit)
            typed.write(control.value?.toString().orEmpty())
            typed.onEdit { control.edited(it.trim().toIntOrNull()) }
            control.write = { typed.write(it?.toString().orEmpty()) }
            control.showError = { message -> layout.error = message }
            return view
        }
        val stepper = look.spec.number == NumberLayout.STEPPER || look.spec.number == NumberLayout.VALUE_STEPPER
        lateinit var typed: Typed
        val step: (Int) -> Unit = { delta ->
            val next = ((control.value ?: control.min) + delta).coerceIn(control.min, control.max)
            typed.write(next.toString())
            control.edited(next)
        }
        val onStep: ((Int) -> Unit)? = if (stepper) step else null
        val icon = if (unit == "%") R.drawable.outline_percent_24 else R.drawable.outline_tune_24
        val built = field(look, arrangeFor(look.spec.number), hint, true, unit, onStep, icon)
        typed = Typed(built.edit)
        typed.write(control.value?.toString().orEmpty())
        typed.onEdit { control.edited(it.trim().toIntOrNull()) }
        val error = errorLine(look)
        control.write = { typed.write(it?.toString().orEmpty()) }
        control.showError = showErrorOn(error)
        return column(look, built.view, error)
    }

    // ── A length of time ──────────────────────────────────────────────────────

    private val PART_NAMES = listOf("Hours", "Minutes", "Seconds")
    private val PART_SHORT = listOf("HH", "MM", "SS")
    private val PART_UNIT = listOf("h", "m", "s")
    private val PART_MAX = listOf(99, 59, 59)

    fun duration(look: Look, hint: String, control: DurationControl): View {
        val ctx = look.context
        val get = arrayOfNulls<() -> Int>(3)
        val put = arrayOfNulls<(Int) -> Unit>(3)
        var writing = false
        val changed: () -> Unit = {
            if (!writing) control.edited((get[0]?.invoke() ?: 0) * 3600 + (get[1]?.invoke() ?: 0) * 60 + (get[2]?.invoke() ?: 0))
        }
        fun bump(i: Int, delta: Int) {
            val next = ((get[i]?.invoke() ?: 0) + delta).coerceIn(0, PART_MAX[i])
            put[i]?.invoke(next)
            changed()
        }
        fun bindEdit(i: Int, edit: EditText) {
            val typed = Typed(edit)
            get[i] = { edit.text?.toString()?.trim()?.toIntOrNull() ?: 0 }
            put[i] = { typed.write(it.toString()) }
            typed.onEdit { changed() }
        }
        val error = errorLine(look)

        val content: View = when (look.spec.duration) {
            DurationLayout.THREE_FIELDS -> LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                for (i in 0..2) {
                    val (view, typed, layout) = outlined(look, PART_SHORT[i], numeric = true, unit = null)
                    get[i] = { typed.edit.text?.toString()?.trim()?.toIntOrNull() ?: 0 }
                    put[i] = { typed.write(it.toString()) }
                    typed.onEdit { changed() }
                    addView(view, lp(0, WRAP, 1f).apply { if (i > 0) marginStart = look.dp(6) })
                    if (i == 0) control.showError = { message -> layout.error = message }
                }
            }
            DurationLayout.SUFFIX_GROUP -> {
                val group = LinearLayout(ctx).apply {
                    orientation = LinearLayout.HORIZONTAL
                    for (i in 0..2) {
                        val edit = editText(look, true, if (i == 0) Box.OUTLINE_LEFT else Box.OUTLINE_MIDDLE, Gravity.CENTER)
                        bindEdit(i, edit)
                        addView(edit, lp(0, WRAP, 1f).apply { if (i > 0) marginStart = -look.dp(1) })
                        addView(addon(look, PART_UNIT[i], if (i == 2) Box.ADDON_RIGHT else Box.ADDON_MIDDLE).apply {
                            layoutParams = lp(WRAP, MATCH).apply { marginStart = -look.dp(1) }
                        })
                    }
                }
                LinearLayout(ctx).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    addView(label(look, hint), lp(0, WRAP, 0.34f))
                    addView(group, lp(0, WRAP, 0.66f))
                }
            }
            DurationLayout.STEPPERS -> LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                for (i in 0..2) {
                    val edit = editText(look, true, Box.NONE)
                    bindEdit(i, edit)
                    val line = LinearLayout(ctx).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        background = box(look, Box.UNDERLINE)
                        addView(edit.apply { setPadding(look.dp(8), look.dp(8), look.dp(2), look.dp(8)) }, lp(0, WRAP, 1f))
                        addView(stepButton(look, "−", 22) { bump(i, -1) })
                        addView(stepButton(look, "+", 22) { bump(i, 1) })
                    }
                    addView(LinearLayout(ctx).apply {
                        orientation = LinearLayout.VERTICAL
                        addView(label(look, PART_NAMES[i], muted = true), lp(MATCH, WRAP).apply { bottomMargin = look.dp(4) })
                        addView(line, lp(MATCH, WRAP))
                    }, lp(0, WRAP, 1f).apply { if (i > 0) marginStart = look.dp(6) })
                }
            }
            DurationLayout.LABELED_FIELDS -> LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                for (i in 0..2) {
                    val edit = editText(look, true, Box.NONE, Gravity.CENTER)
                    bindEdit(i, edit)
                    val shell = LinearLayout(ctx).apply {
                        background = box(look, Box.SHADOW)
                        elevation = look.dp(2).toFloat()
                        addView(edit, lp(MATCH, WRAP))
                    }
                    addView(LinearLayout(ctx).apply {
                        orientation = LinearLayout.VERTICAL
                        addView(label(look, PART_NAMES[i]), lp(MATCH, WRAP).apply { bottomMargin = look.dp(4) })
                        addView(shell, lp(MATCH, WRAP))
                    }, lp(0, WRAP, 1f).apply { if (i > 0) marginStart = look.dp(6) })
                }
            }
            DurationLayout.WHEELS -> LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
                for (i in 0..2) {
                    val picker = NumberPicker(ctx).apply {
                        minValue = 0
                        maxValue = PART_MAX[i]
                        wrapSelectorWheel = i != 0
                        setFormatter { v -> String.format("%02d %s", v, PART_UNIT[i]) }
                        setTextColor(look.p.text)
                        descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
                        setOnValueChangedListener { _, _, _ -> changed() }
                    }
                    get[i] = { picker.value }
                    put[i] = { picker.value = it.coerceIn(0, PART_MAX[i]) }
                    addView(picker, lp(0, WRAP, 1f))
                }
            }
        }

        control.write = { total ->
            writing = true
            val parts = Hms.of(total)
            put[0]?.invoke(parts.hours)
            put[1]?.invoke(parts.minutes)
            put[2]?.invoke(parts.seconds)
            writing = false
        }
        if (look.spec.duration != DurationLayout.THREE_FIELDS) control.showError = showErrorOn(error)
        control.write(control.seconds)
        return column(look, content, error)
    }

    // ── An on/off control ─────────────────────────────────────────────────────

    fun toggle(look: Look, checked: Boolean, onChange: ((Boolean) -> Unit)?): View = when (look.spec.toggle) {
        ToggleLayout.MATERIAL -> SwitchMaterial(look.context).apply {
            isChecked = checked
            setOnCheckedChangeListener { _, now -> onChange?.invoke(now) }
            layoutParams = LinearLayout.LayoutParams(WRAP, WRAP)
        }
        ToggleLayout.FORM_SWITCH, ToggleLayout.IOS_SWITCH -> tintedSwitch(look, checked, onChange)
        ToggleLayout.STATE_TEXT -> LinearLayout(look.context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            val state = label(look, if (checked) "On" else "Off", muted = true)
            addView(tintedSwitch(look, checked) { now ->
                state.text = if (now) "On" else "Off"
                onChange?.invoke(now)
                Unit   // the safe call above would make the lambda's result Unit?
            })
            addView(state, lp(WRAP, WRAP).apply { marginStart = look.dp(6) })
        }
        ToggleLayout.PILL_TEXT -> pill(look, checked, onChange)
    }

    private fun tintedSwitch(look: Look, checked: Boolean, onChange: ((Boolean) -> Unit)?): SwitchMaterial = SwitchMaterial(look.context).apply {
        val p = look.p
        setUseMaterialThemeColors(false)
        val states = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf())
        val thumbOff = if (look.spec.toggle == ToggleLayout.FORM_SWITCH) p.switchOff else WHITE
        val trackOff = if (look.spec.toggle == ToggleLayout.FORM_SWITCH) p.addon else p.switchOff
        thumbTintList = ColorStateList(states, intArrayOf(p.onAccent, thumbOff))
        trackTintList = ColorStateList(states, intArrayOf(p.switchOn, trackOff))
        isChecked = checked
        setOnCheckedChangeListener { _, now -> onChange?.invoke(now) }
    }

    /** Argon's "ON"/"OFF" toggle: the word and a round knob inside one pill. */
    private fun pill(look: Look, checked: Boolean, onChange: ((Boolean) -> Unit)?): View {
        val p = look.p
        var on = checked
        val view = TextView(look.context)
        fun draw() {
            view.text = if (on) "ON" else "OFF"
            view.setTextColor(if (on) p.onAccent else p.muted)
            view.background = GradientDrawable().apply { setColor(if (on) p.switchOn else p.switchOff); cornerRadius = look.dp(13).toFloat() }
            val knob = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(WHITE); setSize(look.dp(22), look.dp(22)) }
            if (on) view.setCompoundDrawablesRelativeWithIntrinsicBounds(null, null, knob, null)
            else view.setCompoundDrawablesRelativeWithIntrinsicBounds(knob, null, null, null)
        }
        view.apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            gravity = Gravity.CENTER
            minWidth = look.dp(54)
            minHeight = look.dp(26)
            compoundDrawablePadding = look.dp(4)
            setPadding(look.dp(3), 0, look.dp(3), 0)
            isClickable = true
            setOnClickListener { on = !on; draw(); onChange?.invoke(on) }
        }
        draw()
        return view
    }

    /** A dot in front of the readout (Argon's badge). */
    fun dot(look: Look): Drawable = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(look.p.accent)
        setSize(look.dp(8), look.dp(8))
    }

    /** Resolves a theme color resource the Material look already uses. */
    fun appColor(ctx: Context, res: Int): Int = ContextCompat.getColor(ctx, res)
}
