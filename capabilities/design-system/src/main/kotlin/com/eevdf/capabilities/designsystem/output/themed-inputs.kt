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
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.NumberPicker
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.eevdf.capabilities.designsystem.R
import com.eevdf.capabilities.designsystem.entities.CardPalette
import com.eevdf.capabilities.designsystem.entities.CardPalettes
import com.eevdf.capabilities.designsystem.entities.ChartColors
import com.eevdf.capabilities.designsystem.entities.ChartPalettes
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
import androidx.annotation.DimenRes
import kotlin.math.roundToInt

/** The saved theme's arrangement table and palette, plus the unit conversions the themed views share. */
internal class Look(val context: Context) {
    private val version = CardThemePrefs.materialVersion(context)
    val spec: CardThemeSpec = CardThemes.spec(CardThemePrefs.get(context), version)
    val p: CardPalette = CardPalettes.of(spec.theme, ThemedInputs.isNight(context), version)
    /** The colors the statistics draw with: series, tones, heat, row text. */
    val chart: ChartColors = ChartPalettes.of(spec.theme, ThemedInputs.isNight(context), version)
    fun dp(v: Int): Int = (v * context.resources.displayMetrics.density).roundToInt()
    /** A size from dimens.xml, in pixels. New code asks for a named dimen here and never types a number. */
    fun px(@DimenRes id: Int): Int = context.resources.getDimensionPixelSize(id)
    /** Sets a text view's size from a dimen in sp (it follows the user's font scale). */
    fun size(view: TextView, @DimenRes id: Int) { view.setTextSize(TypedValue.COMPLEX_UNIT_PX, context.resources.getDimension(id)) }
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

    private enum class Box { OUTLINE, OUTLINE_LEFT, OUTLINE_MIDDLE, ADDON_MIDDLE, ADDON_RIGHT, UNDERLINE, SHADOW, CHIP, TONAL, NONE }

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
        val r = look.px(R.dimen.app_spacing_sm).toFloat()
        return when (kind) {
            Box.OUTLINE -> GradientDrawable().apply { setColor(p.fieldFill); setStroke(look.px(R.dimen.app_hairline), p.fieldLine); cornerRadius = r }
            Box.OUTLINE_LEFT -> GradientDrawable().apply {
                setColor(p.fieldFill); setStroke(look.px(R.dimen.app_hairline), p.fieldLine)
                cornerRadii = floatArrayOf(r, r, 0f, 0f, 0f, 0f, r, r)
            }
            Box.OUTLINE_MIDDLE -> GradientDrawable().apply { setColor(p.fieldFill); setStroke(look.px(R.dimen.app_hairline), p.fieldLine) }
            Box.ADDON_MIDDLE -> GradientDrawable().apply { setColor(p.addon); setStroke(look.px(R.dimen.app_hairline), p.fieldLine) }
            Box.ADDON_RIGHT -> GradientDrawable().apply {
                setColor(p.addon); setStroke(look.px(R.dimen.app_hairline), p.fieldLine)
                cornerRadii = floatArrayOf(0f, 0f, r, r, r, r, 0f, 0f)
            }
            Box.UNDERLINE -> {
                val fill = GradientDrawable().apply { setColor(p.fieldFill) }
                val line = GradientDrawable().apply { setColor(p.fieldLine) }
                LayerDrawable(arrayOf<Drawable>(fill, line)).apply {
                    setLayerGravity(1, Gravity.BOTTOM or Gravity.FILL_HORIZONTAL)
                    setLayerHeight(1, look.px(R.dimen.app_hairline))
                }
            }
            Box.SHADOW -> GradientDrawable().apply { setColor(p.fieldFill); setStroke(look.px(R.dimen.app_hairline), p.fieldLine); cornerRadius = r }
            Box.CHIP -> GradientDrawable().apply { setColor(p.fieldFill); cornerRadius = look.px(R.dimen.app_radius_chip).toFloat() }
            Box.TONAL -> {
                // Material 3's filled field: a tinted block with rounded top corners and a line along the bottom.
                val t = look.px(R.dimen.app_spacing_sm).toFloat()
                val fill = GradientDrawable().apply { setColor(p.fieldFill); cornerRadii = floatArrayOf(t, t, t, t, 0f, 0f, 0f, 0f) }
                val line = GradientDrawable().apply { setColor(p.fieldLine) }
                LayerDrawable(arrayOf<Drawable>(fill, line)).apply {
                    setLayerGravity(1, Gravity.BOTTOM or Gravity.FILL_HORIZONTAL)
                    setLayerHeight(1, look.px(R.dimen.app_spacing_cs))
                }
            }
            Box.NONE -> null
        }
    }

    private fun editText(look: Look, numeric: Boolean, kind: Box, align: Int = Gravity.START): EditText = EditText(look.context).apply {
        inputType = if (numeric) InputType.TYPE_CLASS_NUMBER else InputType.TYPE_CLASS_TEXT
        setSingleLine(true)
        setTextColor(look.p.text)
        setHintTextColor(look.p.muted)
        look.size(this, R.dimen.app_text_size_md)
        gravity = align or Gravity.CENTER_VERTICAL
        background = box(look, kind)
        setPadding(look.px(R.dimen.app_card_gap), look.px(R.dimen.app_spacing_md), look.px(R.dimen.app_card_gap), look.px(R.dimen.app_spacing_md))
    }

    private fun label(look: Look, text: String, muted: Boolean = false): TextView = TextView(look.context).apply {
        this.text = text
        look.size(this, R.dimen.app_text_size_sm)
        setTextColor(if (muted) look.p.muted else look.p.text)
    }

    private fun errorLine(look: Look): TextView = TextView(look.context).apply {
        look.size(this, R.dimen.app_text_size_sm)
        setTextColor(ERROR_RED)
        visibility = View.GONE
        setPadding(0, look.px(R.dimen.app_spacing_cs), 0, 0)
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
        look.size(this, R.dimen.app_text_size_sm)
        setTextColor(look.p.muted)
        gravity = Gravity.CENTER
        background = box(look, kind)
        setPadding(look.px(R.dimen.app_card_gap), 0, look.px(R.dimen.app_card_gap), 0)
    }

    private fun iconView(look: Look, res: Int): ImageView = ImageView(look.context).apply {
        setImageResource(res)
        imageTintList = ColorStateList.valueOf(look.p.muted)
        layoutParams = lp(look.px(R.dimen.app_input_icon), look.px(R.dimen.app_input_icon)).apply { marginEnd = look.px(R.dimen.app_spacing_md) }
    }

    /** A "−" or "+" the finger can hit. */
    private fun stepButton(look: Look, symbol: String, @DimenRes width: Int, onClick: () -> Unit): TextView = TextView(look.context).apply {
        text = symbol
        look.size(this, R.dimen.app_text_size_xl)
        setTextColor(look.p.text)
        gravity = Gravity.CENTER
        isClickable = true
        minHeight = look.px(R.dimen.app_input_min_height)
        layoutParams = lp(look.px(width), MATCH)
        setOnClickListener { onClick() }
    }

    // ── Text, number: one arrangement function for both ───────────────────────

    private enum class Arrange { LEFT_GROUP, ABOVE_UNDERLINE, ABOVE_SHADOW, VALUE_RIGHT, UNDERLINE_ACCENT, TONAL_BOX }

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
                    if (unit != null) addView(addon(look, unit, Box.ADDON_RIGHT).apply { layoutParams = lp(WRAP, MATCH).apply { marginStart = -look.px(R.dimen.app_hairline) } })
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
                        addView(stepButton(look, "−", R.dimen.app_step_width) { onStep(-1) })
                        addView(stepButton(look, "+", R.dimen.app_step_width) { onStep(1) })
                    }
                }
                val col = LinearLayout(ctx).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(label(look, if (unit != null) "$hint $unit" else hint, muted = true), lp(MATCH, WRAP).apply { bottomMargin = look.px(R.dimen.app_spacing_sm) })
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
                    elevation = look.px(R.dimen.app_spacing_cs).toFloat()
                    setPadding(look.px(R.dimen.app_card_gap), 0, 0, 0)
                    addView(iconView(look, iconRes))
                    addView(edit, lp(0, WRAP, 1f))
                }
                val col = LinearLayout(ctx).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(label(look, hint), lp(MATCH, WRAP).apply { bottomMargin = look.px(R.dimen.app_spacing_sm) })
                    addView(shell, lp(MATCH, WRAP))
                }
                Built(col, edit)
            }
            Arrange.UNDERLINE_ACCENT -> {
                // Material 1: an accent-colored label above a bare field with a line under it (the line thickens and takes the
                // accent color while the field has focus).
                val edit = editText(look, numeric, Box.NONE).apply { setPadding(0, look.px(R.dimen.app_spacing_sm), 0, look.px(R.dimen.app_spacing_md)) }
                val line = View(ctx).apply { setBackgroundColor(look.p.fieldLine) }
                edit.setOnFocusChangeListener { _, focused ->
                    line.setBackgroundColor(if (focused) look.p.accent else look.p.fieldLine)
                    line.layoutParams.height = look.px(if (focused) R.dimen.app_spacing_cs else R.dimen.app_hairline)
                    line.requestLayout()
                }
                val col = LinearLayout(ctx).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(label(look, if (unit != null) "$hint ($unit)" else hint).apply { setTextColor(look.p.accent) }, lp(MATCH, WRAP))
                    addView(edit, lp(MATCH, WRAP))
                    addView(line, lp(MATCH, look.px(R.dimen.app_hairline)))
                }
                Built(col, edit)
            }
            Arrange.TONAL_BOX -> {
                // Material 3: a tinted filled box with the label small inside it, at the top.
                val edit = editText(look, numeric, Box.NONE).apply { setPadding(0, look.px(R.dimen.app_spacing_cs), 0, look.px(R.dimen.app_spacing_md)) }
                val shell = LinearLayout(ctx).apply {
                    orientation = LinearLayout.VERTICAL
                    background = box(look, Box.TONAL)
                    setPadding(look.px(R.dimen.app_spacing_lg), look.px(R.dimen.app_spacing_md), look.px(R.dimen.app_spacing_lg), 0)
                    addView(label(look, if (unit != null) "$hint ($unit)" else hint).apply { setTextColor(look.p.accent); look.size(this, R.dimen.app_text_size_caption) }, lp(MATCH, WRAP))
                    addView(edit, lp(MATCH, WRAP))
                }
                Built(shell, edit)
            }
            Arrange.VALUE_RIGHT -> {
                val edit = editText(look, numeric, Box.NONE, Gravity.END)
                val row = LinearLayout(ctx).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    addView(label(look, hint).apply { look.size(this, R.dimen.app_text_size_md) }, lp(0, WRAP, if (onStep != null) 1f else 0.4f))
                    if (onStep != null) {
                        addView(edit.apply { minWidth = look.px(R.dimen.app_touch_min) }, lp(WRAP, WRAP))
                        if (unit != null) addView(label(look, unit, muted = true).apply { setPadding(0, 0, look.px(R.dimen.app_spacing_md), 0) })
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
        addView(stepButton(look, "−", R.dimen.app_step_width_lg) { onStep(-1) })
        addView(View(look.context).apply { setBackgroundColor(look.p.divider); layoutParams = lp(look.px(R.dimen.app_hairline), look.px(R.dimen.app_input_icon)).apply { gravity = Gravity.CENTER_VERTICAL } })
        addView(stepButton(look, "+", R.dimen.app_step_width_lg) { onStep(1) })
    }

    private fun arrangeFor(layout: TextFieldLayout): Arrange = when (layout) {
        TextFieldLayout.LABEL_LEFT -> Arrange.LEFT_GROUP
        TextFieldLayout.LABEL_ABOVE_FILLED -> Arrange.ABOVE_UNDERLINE
        TextFieldLayout.LABEL_ABOVE_ICON -> Arrange.ABOVE_SHADOW
        TextFieldLayout.LABEL_LEFT_VALUE_RIGHT -> Arrange.VALUE_RIGHT
        TextFieldLayout.UNDERLINE_ACCENT -> Arrange.UNDERLINE_ACCENT
        TextFieldLayout.TONAL_BOX -> Arrange.TONAL_BOX
        TextFieldLayout.FLOATING_OUTLINE -> Arrange.LEFT_GROUP   // not used: the outlined form is built from XML
    }

    private fun arrangeFor(layout: NumberLayout): Arrange = when (layout) {
        NumberLayout.SUFFIX_GROUP -> Arrange.LEFT_GROUP
        NumberLayout.STEPPER -> Arrange.ABOVE_UNDERLINE
        NumberLayout.ICON_PREFIX -> Arrange.ABOVE_SHADOW
        NumberLayout.VALUE_STEPPER -> Arrange.VALUE_RIGHT
        NumberLayout.UNDERLINE_ACCENT -> Arrange.UNDERLINE_ACCENT
        NumberLayout.TONAL_BOX -> Arrange.TONAL_BOX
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
                    addView(view, lp(0, WRAP, 1f).apply { if (i > 0) marginStart = look.px(R.dimen.app_spacing_md) })
                    if (i == 0) control.showError = { message -> layout.error = message }
                }
            }
            DurationLayout.SUFFIX_GROUP -> {
                val group = LinearLayout(ctx).apply {
                    orientation = LinearLayout.HORIZONTAL
                    for (i in 0..2) {
                        val edit = editText(look, true, if (i == 0) Box.OUTLINE_LEFT else Box.OUTLINE_MIDDLE, Gravity.CENTER)
                        bindEdit(i, edit)
                        addView(edit, lp(0, WRAP, 1f).apply { if (i > 0) marginStart = -look.px(R.dimen.app_hairline) })
                        addView(addon(look, PART_UNIT[i], if (i == 2) Box.ADDON_RIGHT else Box.ADDON_MIDDLE).apply {
                            layoutParams = lp(WRAP, MATCH).apply { marginStart = -look.px(R.dimen.app_hairline) }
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
                        addView(edit.apply { setPadding(look.px(R.dimen.app_spacing_md), look.px(R.dimen.app_spacing_md), look.px(R.dimen.app_spacing_cs), look.px(R.dimen.app_spacing_md)) }, lp(0, WRAP, 1f))
                        addView(stepButton(look, "−", R.dimen.app_step_width_sm) { bump(i, -1) })
                        addView(stepButton(look, "+", R.dimen.app_step_width_sm) { bump(i, 1) })
                    }
                    addView(LinearLayout(ctx).apply {
                        orientation = LinearLayout.VERTICAL
                        addView(label(look, PART_NAMES[i], muted = true), lp(MATCH, WRAP).apply { bottomMargin = look.px(R.dimen.app_spacing_sm) })
                        addView(line, lp(MATCH, WRAP))
                    }, lp(0, WRAP, 1f).apply { if (i > 0) marginStart = look.px(R.dimen.app_spacing_md) })
                }
            }
            DurationLayout.LABELED_FIELDS -> LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                for (i in 0..2) {
                    val edit = editText(look, true, Box.NONE, Gravity.CENTER)
                    bindEdit(i, edit)
                    val shell = LinearLayout(ctx).apply {
                        background = box(look, Box.SHADOW)
                        elevation = look.px(R.dimen.app_spacing_cs).toFloat()
                        addView(edit, lp(MATCH, WRAP))
                    }
                    addView(LinearLayout(ctx).apply {
                        orientation = LinearLayout.VERTICAL
                        addView(label(look, PART_NAMES[i]), lp(MATCH, WRAP).apply { bottomMargin = look.px(R.dimen.app_spacing_sm) })
                        addView(shell, lp(MATCH, WRAP))
                    }, lp(0, WRAP, 1f).apply { if (i > 0) marginStart = look.px(R.dimen.app_spacing_md) })
                }
            }
            DurationLayout.UNDERLINE_FIELDS, DurationLayout.TONAL_FIELDS -> LinearLayout(ctx).apply {
                val tonal = look.spec.duration == DurationLayout.TONAL_FIELDS
                orientation = LinearLayout.HORIZONTAL
                for (i in 0..2) {
                    val edit = editText(look, true, Box.NONE).apply {
                        setPadding(0, look.px(if (tonal) R.dimen.app_spacing_cs else R.dimen.app_spacing_sm), 0, look.px(R.dimen.app_spacing_md))
                    }
                    bindEdit(i, edit)
                    val name = label(look, PART_NAMES[i]).apply {
                        setTextColor(look.p.accent)
                        if (tonal) look.size(this, R.dimen.app_text_size_caption)
                    }
                    val cell = LinearLayout(ctx).apply {
                        orientation = LinearLayout.VERTICAL
                        addView(name, lp(MATCH, WRAP))
                        addView(edit, lp(MATCH, WRAP))
                        if (tonal) {
                            background = box(look, Box.TONAL)
                            setPadding(look.px(R.dimen.app_spacing_lg), look.px(R.dimen.app_spacing_md), look.px(R.dimen.app_spacing_lg), 0)
                        } else {
                            addView(View(ctx).apply { setBackgroundColor(look.p.fieldLine) }, lp(MATCH, look.px(R.dimen.app_hairline)))
                        }
                    }
                    addView(cell, lp(0, WRAP, 1f).apply { if (i > 0) marginStart = look.px(if (tonal) R.dimen.app_spacing_md else R.dimen.app_spacing_lg) })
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
        ToggleLayout.FORM_SWITCH, ToggleLayout.IOS_SWITCH, ToggleLayout.RAISED_SWITCH -> tintedSwitch(look, checked, onChange)
        ToggleLayout.LARGE_SWITCH -> largeSwitch(look, checked, onChange)
        ToggleLayout.STATE_TEXT -> LinearLayout(look.context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            val state = label(look, if (checked) "On" else "Off", muted = true)
            addView(tintedSwitch(look, checked) { now ->
                state.text = if (now) "On" else "Off"
                onChange?.invoke(now)
                Unit   // the safe call above would make the lambda's result Unit?
            })
            addView(state, lp(WRAP, WRAP).apply { marginStart = look.px(R.dimen.app_spacing_md) })
        }
        ToggleLayout.PILL_TEXT -> pill(look, checked, onChange)
    }

    private fun tintedSwitch(look: Look, checked: Boolean, onChange: ((Boolean) -> Unit)?): SwitchMaterial = SwitchMaterial(look.context).apply {
        val p = look.p
        setUseMaterialThemeColors(false)
        val states = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf())
        val raised = look.spec.toggle == ToggleLayout.RAISED_SWITCH
        val soft = look.spec.toggle == ToggleLayout.FORM_SWITCH || raised
        val thumbOff = if (soft) p.switchOff else WHITE
        val trackOff = if (look.spec.toggle == ToggleLayout.FORM_SWITCH) p.addon else if (raised) 0x66000000 or (p.fieldLine and 0x00FFFFFF) else p.switchOff
        // Material 1: the thumb is the accent color on a track of the same color, half see-through.
        val thumbOn = if (raised) p.switchOn else p.onAccent
        val trackOn = if (raised) 0x80000000.toInt() or (p.switchOn and 0x00FFFFFF) else p.switchOn
        thumbTintList = ColorStateList(states, intArrayOf(thumbOn, thumbOff))
        trackTintList = ColorStateList(states, intArrayOf(trackOn, trackOff))
        isChecked = checked
        setOnCheckedChangeListener { _, now -> onChange?.invoke(now) }
    }

    /**
     * Material 3's switch: a 52 x 32 dp track, a small knob when off, a larger plain one when on. Drawn here because the
     * library's own M3 switch needs the Material 3 app theme.
     */
    private fun largeSwitch(look: Look, checked: Boolean, onChange: ((Boolean) -> Unit)?): View {
        val p = look.p
        var on = checked
        val track = FrameLayout(look.context)
        val knob = View(look.context)
        track.addView(knob)
        fun draw() {
            track.background = GradientDrawable().apply {
                cornerRadius = look.px(R.dimen.app_switch_track_radius).toFloat()
                if (on) setColor(p.switchOn) else { setColor(p.fieldFill); setStroke(look.px(R.dimen.app_spacing_cs), p.switchOff) }
            }
            knob.background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(if (on) p.onAccent else p.switchOff) }
            val size = look.px(if (on) R.dimen.app_spacing_cl else R.dimen.app_spacing_xl)
            knob.layoutParams = FrameLayout.LayoutParams(size, size).apply {
                gravity = Gravity.CENTER_VERTICAL or (if (on) Gravity.END else Gravity.START)
                if (on) marginEnd = look.px(R.dimen.app_spacing_sm) else marginStart = look.px(R.dimen.app_spacing_md)
            }
        }
        track.layoutParams = LinearLayout.LayoutParams(look.px(R.dimen.app_switch_track_width), look.px(R.dimen.app_switch_track_height))
        track.isClickable = true
        track.setOnClickListener { on = !on; draw(); onChange?.invoke(on) }
        draw()
        return track
    }

    /** Argon's "ON"/"OFF" toggle: the word and a round knob inside one pill. */
    private fun pill(look: Look, checked: Boolean, onChange: ((Boolean) -> Unit)?): View {
        val p = look.p
        var on = checked
        val view = TextView(look.context)
        fun draw() {
            view.text = if (on) "ON" else "OFF"
            view.setTextColor(if (on) p.onAccent else p.muted)
            view.background = GradientDrawable().apply { setColor(if (on) p.switchOn else p.switchOff); cornerRadius = look.px(R.dimen.app_switch_pill_radius).toFloat() }
            val knob = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(WHITE); setSize(look.px(R.dimen.app_switch_pill_knob), look.px(R.dimen.app_switch_pill_knob)) }
            if (on) view.setCompoundDrawablesRelativeWithIntrinsicBounds(null, null, knob, null)
            else view.setCompoundDrawablesRelativeWithIntrinsicBounds(knob, null, null, null)
        }
        view.apply {
            look.size(this, R.dimen.app_text_size_caption)
            gravity = Gravity.CENTER
            minWidth = look.px(R.dimen.app_switch_pill_width)
            minHeight = look.px(R.dimen.app_switch_pill_height)
            compoundDrawablePadding = look.px(R.dimen.app_spacing_sm)
            setPadding(look.px(R.dimen.app_spacing_sm), 0, look.px(R.dimen.app_spacing_sm), 0)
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
        setSize(look.px(R.dimen.app_spacing_md), look.px(R.dimen.app_spacing_md))
    }

    /** Resolves a theme color resource the Material look already uses. */
    fun appColor(ctx: Context, res: Int): Int = ContextCompat.getColor(ctx, res)
}
