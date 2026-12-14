package com.eevdf.capabilities.designsystem.output

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.EditText
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.eevdf.capabilities.designsystem.R
import com.eevdf.capabilities.designsystem.entities.Chrome
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog

/** One line of a [ListSheet]: a section header, a choosable row, or a hairline. */
sealed class SheetItem {
    /** A small section title ("Recent"). Shown in capitals in the look's accent color. */
    class Header(val text: String) : SheetItem()
    /** A row with a radio-style mark ([marked] = the current choice). [onTap] runs when the row is tapped. */
    class Row(val label: String, val marked: Boolean, val onTap: () -> Unit) : SheetItem()
    object Divider : SheetItem()
}

/**
 * A bottom sheet for choosing one thing from a long list: from the top the drag handle, a title row (with a back arrow while the host
 * says so), a search field, the rows, and the Close button. The search is the same size as Close. The sheet cannot be dragged or
 * dismissed by a tap outside; the Close button (or Back) closes it. It is drawn in the look's surface, corner and colors; Material 2
 * keeps the app's own.
 *
 * The sheet only draws: the host decides which rows a query leaves ([onQuery] → [setItems]) and what a tap does. Built in code, for a
 * `DialogFragment` whose dialog is a [BottomSheetDialog]: put [content] in the fragment and call [prepare] once the dialog is shown.
 */
class ListSheet private constructor(
    val content: View,
    private val title: TextView,
    private val back: ImageButton,
    private val search: EditText,
    private val adapter: Rows,
) {
    fun setTitle(text: String) { title.text = text }

    fun setBackVisible(visible: Boolean) { back.visibility = if (visible) View.VISIBLE else View.GONE }

    /** Replaces the rows. */
    fun setItems(items: List<SheetItem>) = adapter.submit(items)

    /** Empties the search field (which reports the empty query to [Companion.build]'s `onQuery`). */
    fun clearQuery() { search.setText("") }

    /** Locks a shown dialog open: full height, no drag, no outside tap, lifted above the keyboard. Call from the fragment's `onStart`. */
    fun prepare(dialog: BottomSheetDialog, keyboardOnOpen: Boolean = false) {
        (content.parent as? View)?.setBackgroundColor(Color.TRANSPARENT)
        dialog.behavior.apply {
            skipCollapsed = true
            state = BottomSheetBehavior.STATE_EXPANDED
            isHideable = false
            isDraggable = false
        }
        dialog.setCanceledOnTouchOutside(false)
        val resize = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
        dialog.window?.setSoftInputMode(if (keyboardOnOpen) resize or WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE else resize)
    }

    companion object {
        /**
         * Builds the sheet's content for [dialog]. [onQuery] gets the search text on every change; [onBack] runs when the back arrow is tapped.
         */
        fun build(context: Context, dialog: BottomSheetDialog, hint: String, onQuery: (String) -> Unit, onBack: () -> Unit): ListSheet {
            val look = Look(context).takeIf { it.spec.chrome != Chrome.PLAIN }
            val res = context.resources
            val padding = res.getDimensionPixelSize(R.dimen.app_card_padding_md)
            val gap = res.getDimensionPixelSize(R.dimen.app_spacing_md)
            val textColor = look?.p?.text ?: ContextCompat.getColor(context, R.color.app_text_title)
            val accent = look?.p?.accent ?: ContextCompat.getColor(context, R.color.app_text_label)

            val root = OptionSheet.sheetRoot(context, look)
            val close = OptionSheet.closeButton(context, dialog, look)

            val backButton = ImageButton(context).apply {
                setImageResource(R.drawable.outline_chevron_left_24)
                imageTintList = ColorStateList.valueOf(accent)
                background = null
                contentDescription = "Back"
                visibility = View.GONE
                setOnClickListener { onBack() }
            }
            val titleText = TextView(context).apply {
                setTextSize(TypedValue.COMPLEX_UNIT_PX, res.getDimension(R.dimen.app_text_size_lg))
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                setTextColor(textColor)
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
            }
            val titleRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(padding, 0, padding, 0)
                addView(backButton, LinearLayout.LayoutParams(res.getDimensionPixelSize(R.dimen.app_btn_icon), res.getDimensionPixelSize(R.dimen.app_btn_icon)))
                addView(titleText, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            }
            root.addView(titleRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, res.getDimensionPixelSize(R.dimen.app_size_row)))

            val search = OptionSheet.addSearch(root, look, hint, close, onQuery)

            val rows = Rows(context, look)
            val list = CappedRecycler(context, (res.displayMetrics.heightPixels * LIST_SHARE).toInt()).apply {
                layoutManager = LinearLayoutManager(context)
                adapter = rows
                clipToPadding = false
                setPadding(0, gap, 0, 0)
            }
            root.addView(list, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            OptionSheet.addClose(root, close)
            return ListSheet(root, titleText, backButton, search, rows)
        }

        /** How much of the screen's height the list may take. */
        private const val LIST_SHARE = 0.6f
    }

    /** A list as tall as its rows but never taller than [maxHeight]. */
    private class CappedRecycler(context: Context, private val maxHeight: Int) : RecyclerView(context) {
        override fun onMeasure(widthSpec: Int, heightSpec: Int) {
            super.onMeasure(widthSpec, View.MeasureSpec.makeMeasureSpec(maxHeight, View.MeasureSpec.AT_MOST))
        }
    }

    private class Rows(private val context: Context, private val look: Look?) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        private var items: List<SheetItem> = emptyList()

        fun submit(newItems: List<SheetItem>) {
            items = newItems
            notifyDataSetChanged()
        }

        override fun getItemCount() = items.size

        override fun getItemViewType(position: Int) = when (items[position]) {
            is SheetItem.Header -> HEADER
            is SheetItem.Divider -> DIVIDER
            is SheetItem.Row -> ROW
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val res = context.resources
            val padding = res.getDimensionPixelSize(R.dimen.app_card_padding_md)
            val view: View = when (viewType) {
                HEADER -> TextView(context).apply {
                    setTextSize(TypedValue.COMPLEX_UNIT_PX, res.getDimension(R.dimen.app_text_size_caption))
                    typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                    letterSpacing = ResourcesCompat.getFloat(res, R.dimen.app_alert_letter_spacing)
                    setTextColor(look?.p?.accent ?: ContextCompat.getColor(context, R.color.app_text_label))
                    setPadding(padding, res.getDimensionPixelSize(R.dimen.app_spacing_md), padding, res.getDimensionPixelSize(R.dimen.app_spacing_cs))
                }
                DIVIDER -> View(context).apply {
                    setBackgroundColor(look?.p?.divider ?: ContextCompat.getColor(context, R.color.divider))
                }
                else -> FrameHolderView(context)
            }
            view.layoutParams = RecyclerView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                if (viewType == DIVIDER) res.getDimensionPixelSize(R.dimen.app_divider) else ViewGroup.LayoutParams.WRAP_CONTENT,
            )
            return object : RecyclerView.ViewHolder(view) {}
        }

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            when (val item = items[position]) {
                is SheetItem.Header -> (holder.itemView as TextView).text = item.text.uppercase()
                is SheetItem.Divider -> Unit
                is SheetItem.Row -> (holder.itemView as FrameHolderView).show(OptionRows.rowView(context, item.label, item.marked, look = look) { item.onTap() })
            }
        }

        private companion object {
            const val HEADER = 0
            const val ROW = 1
            const val DIVIDER = 2
        }
    }

    /** Holds one option row, swapped when the item changes. */
    private class FrameHolderView(context: Context) : android.widget.FrameLayout(context) {
        fun show(row: View) {
            removeAllViews()
            addView(row, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        }
    }
}
