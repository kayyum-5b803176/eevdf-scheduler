package com.eevdf.capabilities.designsystem.output

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListAdapter
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.eevdf.capabilities.designsystem.R
import com.eevdf.capabilities.designsystem.entities.Chrome

/**
 * The rows of a tab's pop-up menu: one centred, single-line, ellipsized label per row (one step above the body size, medium weight),
 * so a long label is cut short rather than widening a menu that is as wide as its tab. With [dots] each row also has a narrow status
 * column on its left (the dot, centred) and a hairline between it and the label. Colors follow the look.
 */
object TabMenu {

    fun adapter(context: Context, labels: List<String>, dots: List<Drawable>? = null): ListAdapter = object : BaseAdapter() {
        override fun getCount() = labels.size
        override fun getItem(position: Int): Any = labels[position]
        override fun getItemId(position: Int) = position.toLong()
        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View = row(context, labels[position], dots?.get(position))
    }

    private fun row(context: Context, label: String, dot: Drawable?): View {
        val look = Look(context)
        val themed = look.spec.chrome != Chrome.PLAIN || look.p.page != 0
        val res = context.resources
        val text = TextView(context).apply {
            this.text = label
            val side = res.getDimensionPixelSize(R.dimen.app_spacing_sm)
            val vertical = res.getDimensionPixelSize(R.dimen.app_card_padding_sm)
            setPadding(side, vertical, side, vertical)
            gravity = Gravity.CENTER
            setTextSize(TypedValue.COMPLEX_UNIT_PX, res.getDimension(R.dimen.app_text_size_lg))
            setTextColor(if (themed) look.p.text else ContextCompat.getColor(context, R.color.app_text_body))
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        if (dot == null) {
            text.layoutParams = AbsListLayout.rowParams()
            return text
        }
        return LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = AbsListLayout.rowParams()
            val status = FrameLayout(context).apply {
                addView(ImageView(context).apply {
                    setImageDrawable(dot)
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                }, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
            }
            addView(status, LinearLayout.LayoutParams(res.getDimensionPixelSize(R.dimen.app_spacing_xl), ViewGroup.LayoutParams.MATCH_PARENT))
            addView(View(context).apply {
                setBackgroundColor(if (themed) look.p.divider else ContextCompat.getColor(context, R.color.app_divider_inner))
            }, LinearLayout.LayoutParams(res.getDimensionPixelSize(R.dimen.app_divider), ViewGroup.LayoutParams.MATCH_PARENT))
            addView(text, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
    }

    private object AbsListLayout {
        fun rowParams() = android.widget.AbsListView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
    }
}
