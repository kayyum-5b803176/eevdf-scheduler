package com.eevdf.capabilities.designsystem.screens

import android.content.Context
import android.content.res.ColorStateList
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.eevdf.capabilities.designsystem.R
import com.eevdf.capabilities.designsystem.entities.Chrome
import com.eevdf.capabilities.designsystem.output.Look

/**
 * One row of a `panel` card's list: a title, a smaller line under it and, when [onDelete] is given, a close button at the end.
 * [onClick] and [onLongClick], when given, make the whole row tappable or holdable. The line under the title may have several lines.
 * The design system draws it, in the look's colors and sizes; code only says what the row holds and what a tap, a hold or the button does.
 */
class PanelRow(
    val title: String,
    val subtitle: String,
    val onDelete: (() -> Unit)? = null,
    val onClick: (() -> Unit)? = null,
    val onLongClick: (() -> Unit)? = null,
)

/** Draws [PanelRow]s into a panel's container. */
internal object PanelRows {

    fun fill(container: LinearLayout, rows: List<PanelRow>) {
        container.removeAllViews()
        for (row in rows) container.addView(view(container.context, row),
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    private fun view(context: Context, row: PanelRow): View {
        val look = Look(context)
        val themed = look.spec.chrome != Chrome.PLAIN
        val titleColor = if (themed) look.p.text else ContextCompat.getColor(context, R.color.app_text_label)
        val subColor = if (themed) look.p.muted else ContextCompat.getColor(context, R.color.app_text_caption)
        val res = context.resources

        val texts = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(TextView(context).apply {
                text = row.title
                setTextSize(TypedValue.COMPLEX_UNIT_PX, res.getDimension(R.dimen.app_text_size_md))
                setTextColor(titleColor)
            })
            addView(TextView(context).apply {
                text = row.subtitle
                setTextSize(TypedValue.COMPLEX_UNIT_PX, res.getDimension(R.dimen.app_text_size_sm))
                setTextColor(subColor)
            })
        }
        return LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            val v = res.getDimensionPixelSize(R.dimen.app_spacing_md)
            setPadding(0, v, 0, v)
            if (row.onClick != null || row.onLongClick != null) {
                val ripple = TypedValue()
                if (context.theme.resolveAttribute(android.R.attr.selectableItemBackground, ripple, true)) setBackgroundResource(ripple.resourceId)
                row.onClick?.let { tap -> setOnClickListener { tap() } }
                row.onLongClick?.let { hold -> setOnLongClickListener { hold(); true } }
            }
            addView(texts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            row.onDelete?.let { delete ->
                val size = res.getDimensionPixelSize(R.dimen.app_btn_icon)
                addView(ImageButton(context).apply {
                    setImageResource(R.drawable.outline_close_24)
                    imageTintList = ColorStateList.valueOf(subColor)
                    val ripple = TypedValue()
                    if (context.theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, ripple, true)) setBackgroundResource(ripple.resourceId)
                    else background = null
                    contentDescription = "Delete"
                    setOnClickListener { delete() }
                }, LinearLayout.LayoutParams(size, size))
            }
        }
    }
}
