package com.eevdf.capabilities.designsystem.output

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.eevdf.capabilities.designsystem.R
import com.eevdf.capabilities.designsystem.entities.Chrome

/**
 * The sheet of colour presets (Display > Theme > Color preset): one radio-marked row per [ColorPreset] with a strip of four swatches
 * (toolbar, accent, page, timer card). A tap applies the preset at once and moves the mark; the sheet stays open until Close, so
 * presets can be tried one after another.
 */
object PresetSheet {

    /** [onApplied] runs after each tap (the card behind the sheet can update its line); [onClosed] when the sheet goes away. */
    fun show(context: Context, onApplied: () -> Unit, onClosed: () -> Unit) {
        val look = Look(context).takeIf { it.spec.chrome != Chrome.PLAIN }
        val res = context.resources
        val gap = res.getDimensionPixelSize(R.dimen.app_spacing_md)
        val muted = look?.p?.muted ?: ContextCompat.getColor(context, R.color.app_text_hint)
        val marks = ArrayList<Pair<ColorPreset, RadioButton>>()
        val current = ColorPresets.active(context)

        val dialog = OptionSheet.present(context, look, null, false) { rows, _ ->
            for (preset in ColorPresets.all) {
                val row = OptionRows.rowView(context, preset.label, preset == current, look = look) { _ ->
                    ColorPresets.apply(context, preset)
                    for ((p, mark) in marks) mark.isChecked = p == preset
                    onApplied()
                } as LinearLayout
                marks += preset to (row.getChildAt(0) as RadioButton)
                val label = row.getChildAt(1) as TextView
                preset.about?.let { about ->
                    label.text = SpannableString(preset.label + "\n" + about).apply {
                        val start = preset.label.length + 1
                        setSpan(RelativeSizeSpan(SUBTITLE_SIZE), start, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                        setSpan(ForegroundColorSpan(muted), start, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    }
                }
                label.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                row.addView(strip(context, preset, look), LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = gap })
                rows.addView(row, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            }
        }
        dialog.setOnDismissListener { onClosed() }
    }

    /** Toolbar, accent, page and timer card of [preset] in light mode; a role the preset leaves to the look is an empty outlined chip. */
    private fun strip(context: Context, preset: ColorPreset, look: Look?): View {
        val res = context.resources
        val size = res.getDimensionPixelSize(R.dimen.app_preset_chip)
        val gap = res.getDimensionPixelSize(R.dimen.app_swatch_gap)
        val line = look?.p?.divider ?: ContextCompat.getColor(context, R.color.divider)
        return LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            for (role in listOf(ThemeRole.TOOLBAR, ThemeRole.ACCENT, ThemeRole.PAGE, ThemeRole.TIMER)) {
                val color = PaletteColors.color(context, preset.picks[role]?.light)
                addView(View(context).apply {
                    background = GradientDrawable().apply {
                        if (color != null) setColor(color)
                        cornerRadius = res.getDimension(R.dimen.app_swatch_corner)
                        setStroke(res.getDimensionPixelSize(R.dimen.app_hairline), line)
                    }
                }, LinearLayout.LayoutParams(size, size).apply { if (childCount > 0) marginStart = gap })
            }
        }
    }

    /** How large a preset's second line is next to its name. */
    private const val SUBTITLE_SIZE = 0.8f
}
