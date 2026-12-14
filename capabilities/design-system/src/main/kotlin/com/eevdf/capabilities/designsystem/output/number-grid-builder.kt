package com.eevdf.capabilities.designsystem.output

import android.app.Dialog
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.text.InputFilter
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.eevdf.capabilities.designsystem.R
import com.eevdf.capabilities.designsystem.entities.ButtonLayout
import com.eevdf.capabilities.designsystem.entities.Chrome
import com.google.android.material.button.MaterialButton
import com.google.android.material.button.MaterialButtonToggleGroup

/** One number-only box of a [NumberGridSpec]: the id the host finds it by, its label, its length limit and whether Enter finishes. */
public class NumberBoxSpec(public val id: Int, public val hint: String, public val maxLength: Int, public val last: Boolean = false)

/** A dialog's content: a title with an info icon, a two-way switch, and rows of number boxes. Every view is found by the ids given here. */
public class NumberGridSpec(
    public val titleId: Int,
    public val infoId: Int,
    public val groupId: Int,
    public val firstId: Int,
    public val firstLabel: String,
    public val secondId: Int,
    public val secondLabel: String,
    public val rows: List<List<NumberBoxSpec>>,
)

/** The built views. [boxes] are in reading order, row by row. */
public class NumberGridViews internal constructor(
    public val title: View,
    public val titleText: TextView,
    public val info: InfoIconView,
    public val content: View,
    public val group: MaterialButtonToggleGroup,
    public val boxes: List<EditText>,
)

/**
 * Builds a small form dialog's content in code, drawn the way the chosen look draws forms: the number boxes as the look arranges its
 * number fields (label above, floating outline, underline, tonal), the two-way switch as the look's buttons, and the dialog's surface
 * and corner from the look. The host keeps what the dialog does; this only draws it. Replaces the stock Material layout the wake prompt
 * used in every look.
 */
public object NumberGridBuilder {

    private const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
    private const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

    public fun build(context: Context, spec: NumberGridSpec): NumberGridViews {
        val look = Look(context)
        val themed = look.spec.chrome != Chrome.PLAIN
        val titleColor = if (themed) look.p.text else ContextCompat.getColor(context, R.color.app_text_title)

        val titleText = TextView(context).apply {
            id = spec.titleId
            look.size(this, R.dimen.app_text_size_xl)
            typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
            setTextColor(titleColor)
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        val info = InfoIconView(context).apply {
            id = spec.infoId
            if (themed) imageTintList = ColorStateList.valueOf(look.p.muted)
        }
        val title = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(look.px(R.dimen.app_card_padding_md), look.px(R.dimen.app_spacing_xl), look.px(R.dimen.app_spacing_md), 0)
            addView(titleText, LinearLayout.LayoutParams(0, WRAP, 1f))
            addView(info, LinearLayout.LayoutParams(look.px(R.dimen.app_btn_icon), look.px(R.dimen.app_btn_icon)).apply { marginStart = look.px(R.dimen.app_spacing_md) })
        }

        val first = modeButton(look, spec.firstId, spec.firstLabel)
        val second = modeButton(look, spec.secondId, spec.secondLabel)
        val group = MaterialButtonToggleGroup(context).apply {
            id = spec.groupId
            isSingleSelection = true
            isSelectionRequired = true
            addView(first, LinearLayout.LayoutParams(0, WRAP, 1f))
            addView(second, LinearLayout.LayoutParams(0, WRAP, 1f))
        }

        val boxes = ArrayList<EditText>()
        val content = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(look.px(R.dimen.app_card_padding_md), look.px(R.dimen.app_spacing_lg), look.px(R.dimen.app_card_padding_md), 0)
            addView(group, LinearLayout.LayoutParams(MATCH, WRAP))
            spec.rows.forEach { row ->
                val line = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
                row.forEachIndexed { i, box ->
                    val (view, edit) = ThemedInputs.numberBox(look, box.hint)
                    edit.id = box.id
                    edit.filters = arrayOf(InputFilter.LengthFilter(box.maxLength))
                    edit.imeOptions = if (box.last) EditorInfo.IME_ACTION_DONE else EditorInfo.IME_ACTION_NEXT
                    boxes.add(edit)
                    line.addView(view, LinearLayout.LayoutParams(0, WRAP, 1f).apply { if (i < row.size - 1) marginEnd = look.px(R.dimen.app_spacing_md) })
                }
                addView(line, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = look.px(R.dimen.app_spacing_md) })
            }
        }
        return NumberGridViews(title, titleText, info, content, group, boxes)
    }

    /** Gives a themed look's dialog its surface and corner (Material 2 keeps the stock dialog). Call after the dialog is created. */
    public fun paint(dialog: Dialog) {
        val look = Look(dialog.context)
        if (look.spec.chrome == Chrome.PLAIN) return
        val shape = GradientDrawable().apply {
            setColor(look.p.surface)
            cornerRadius = look.dp(look.spec.cornerDp ?: 12).toFloat()
        }
        dialog.window?.setBackgroundDrawable(shape)
    }

    private fun modeButton(look: Look, id: Int, label: String): MaterialButton =
        MaterialButton(look.context, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
            this.id = id
            text = label
            if (look.spec.chrome != Chrome.PLAIN) {
                val p = look.p
                val checked = intArrayOf(android.R.attr.state_checked)
                backgroundTintList = ColorStateList(arrayOf(checked, intArrayOf()), intArrayOf(p.accent, 0))
                setTextColor(ColorStateList(arrayOf(checked, intArrayOf()), intArrayOf(p.onAccent, p.accent)))
                strokeColor = ColorStateList.valueOf(p.accent)
                cornerRadius = when (look.spec.buttons) {
                    ButtonLayout.PILL -> look.px(R.dimen.app_button_pill_radius)
                    ButtonLayout.RAISED_FLAT -> look.px(R.dimen.app_spacing_cs)
                    ButtonLayout.OUTLINED -> look.px(R.dimen.app_spacing_sm)
                }
            }
        }
}
