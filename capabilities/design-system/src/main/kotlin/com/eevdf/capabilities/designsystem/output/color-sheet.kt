package com.eevdf.capabilities.designsystem.output

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.eevdf.capabilities.designsystem.R
import com.eevdf.capabilities.designsystem.entities.Chrome
import com.google.android.material.button.MaterialButton

/**
 * The sheet that picks the colour of one [ThemeRole]: the app's palette (13 families by 7 lumen codes) and nothing else, no free
 * colour and no hex field. A tap on a swatch picks it for the modes the Light / Dark / Both chips name; "Use look's color" clears
 * the role for those modes. Below the grid one line names the pick and how readable the text on it is.
 *
 * It does not save anything: it reports each pick through [show]'s `onPick`, and the screen decides when to keep it.
 */
object ColorSheet {

    /**
     * Opens the sheet for [role]. [current] gives the token now chosen for light (false) or dark (true) mode, null for the look's own;
     * [onPick] is told every pick and every clear, with the modes it is for.
     */
    fun show(context: Context, role: ThemeRole, current: (night: Boolean) -> String?, onPick: (ThemeMode, String?) -> Unit) {
        val look = Look(context).takeIf { it.spec.chrome != Chrome.PLAIN }
        val res = context.resources
        val padding = res.getDimensionPixelSize(R.dimen.app_card_padding_md)
        val gap = res.getDimensionPixelSize(R.dimen.app_spacing_md)
        val swatchGap = res.getDimensionPixelSize(R.dimen.app_swatch_gap)
        val text = look?.p?.text ?: ContextCompat.getColor(context, R.color.app_text_title)
        val muted = look?.p?.muted ?: ContextCompat.getColor(context, R.color.app_text_hint)
        val accent = look?.p?.accent ?: ContextCompat.getColor(context, R.color.app_text_label)
        val line = look?.p?.divider ?: ContextCompat.getColor(context, R.color.divider)
        val night = ThemedInputs.isNight(context)
        val bodyText = look?.p?.text ?: ContextCompat.getColor(context, R.color.app_text_body)

        var mode = ThemeMode.BOTH
        var picked: String? = current(night)
        val swatches = ArrayList<Pair<String, View>>()
        lateinit var status: TextView
        val chips = ArrayList<Pair<ThemeMode, TextView>>()

        fun swatchBackground(color: Int, ring: Boolean) = GradientDrawable().apply {
            setColor(color)
            cornerRadius = res.getDimension(R.dimen.app_swatch_corner)
            if (ring) setStroke(res.getDimensionPixelSize(R.dimen.app_swatch_picked_stroke), text)
            else setStroke(res.getDimensionPixelSize(R.dimen.app_hairline), line)
        }

        fun chipBackground(on: Boolean) = GradientDrawable().apply {
            cornerRadius = res.getDimension(R.dimen.app_swatch_corner)
            if (on) { setColor(accent and 0x00FFFFFF or CHIP_FILL); setStroke(res.getDimensionPixelSize(R.dimen.app_hairline), accent) }
            else setStroke(res.getDimensionPixelSize(R.dimen.app_hairline), line)
        }

        fun refresh() {
            for ((token, view) in swatches) view.background = swatchBackground(PaletteColors.color(context, token) ?: 0, token == picked)
            for ((m, chip) in chips) {
                chip.background = chipBackground(m == mode)
                chip.setTextColor(if (m == mode) accent else muted)
            }
            val swatch = PaletteColors.swatch(picked)
            val color = swatch?.let { ContextCompat.getColor(context, it.res) }
            status.text = if (swatch == null || color == null) "Look's own" else {
                val against = if (role == ThemeRole.PAGE) bodyText else ThemeColors.on(context, color)
                val ratio = ThemeColors.contrast(against, color)
                val read = if (ratio >= ThemeColors.MIN_CONTRAST) "" else " · hard to read"
                "${swatch.label} · text contrast ${String.format("%.1f", ratio)} : 1$read"
            }
        }

        OptionSheet.present(context, look, null, false) { rows, dialog ->
            fun label(t: String, color: Int, sizeRes: Int, bold: Boolean = false) = TextView(context).apply {
                this.text = t
                setTextColor(color)
                setTextSize(TypedValue.COMPLEX_UNIT_PX, res.getDimension(sizeRes))
                if (bold) typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            }

            rows.addView(label(role.label, text, R.dimen.app_text_size_lg, true), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                setMargins(padding, 0, padding, gap)
            })

            val chipRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            for ((m, name) in listOf(ThemeMode.LIGHT to "Light", ThemeMode.DARK to "Dark", ThemeMode.BOTH to "Both")) {
                val chip = label(name, muted, R.dimen.app_text_size_md).apply {
                    gravity = Gravity.CENTER
                    setPadding(0, gap, 0, gap)
                    setOnClickListener {
                        mode = m
                        picked = current(if (m == ThemeMode.BOTH) night else m == ThemeMode.DARK)
                        refresh()
                    }
                }
                chips += m to chip
                chipRow.addView(chip, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (chipRow.childCount > 0) marginStart = swatchGap
                })
            }
            rows.addView(chipRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                setMargins(padding, 0, padding, gap)
            })

            for (family in PaletteColors.families) {
                val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
                row.addView(label(family.first().family, muted, R.dimen.app_text_size_caption), LinearLayout.LayoutParams(res.getDimensionPixelSize(R.dimen.app_swatch_label_width), ViewGroup.LayoutParams.WRAP_CONTENT))
                for (swatch in family) {
                    val view = View(context).apply {
                        contentDescription = swatch.label
                        setOnClickListener {
                            picked = swatch.token
                            onPick(mode, swatch.token)
                            refresh()
                        }
                    }
                    swatches += swatch.token to view
                    row.addView(view, LinearLayout.LayoutParams(0, res.getDimensionPixelSize(R.dimen.app_swatch_height), 1f).apply {
                        if (row.childCount > 1) marginStart = swatchGap
                    })
                }
                rows.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    setMargins(padding, 0, padding, swatchGap)
                })
            }

            status = label("", text, R.dimen.app_text_size_md)
            rows.addView(status, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                setMargins(padding, gap, padding, gap)
            })

            val reset = MaterialButton(context, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
                this.text = "Use look's color"
                if (look != null) ThemedChrome.button(this, false, look)
                setOnClickListener {
                    picked = null
                    onPick(mode, null)
                    refresh()
                }
            }
            rows.addView(reset, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                setMargins(padding, 0, padding, 0)
            })
            refresh()
        }
    }

    /** How much of a chip's own colour fills the picked Light / Dark / Both chip (alpha, over the sheet). */
    private const val CHIP_FILL = 0x22000000
}
