package com.eevdf.capabilities.designsystem.screens

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.RippleDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.widget.TextViewCompat
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.eevdf.capabilities.designsystem.R
import com.eevdf.capabilities.designsystem.output.ScreenChrome
import com.eevdf.capabilities.designsystem.output.ScreenColors
import com.eevdf.capabilities.designsystem.output.ToneColors

/**
 * One row of a `list`: a [title] with a [trailing] text at its end (a time, a state), a smaller [subtitle], and a [body] that shows
 * two lines until the row is [expanded]. An expanded row with an [actionLabel] also shows that action (for example Copy), which
 * runs [onAction]. [key] says which row is which, so a redraw only changes what changed. Code says what the row holds; the design
 * system draws it, in the look's colors and sizes. A [note] is one line in the warning color under the body (what is wrong with
 * this row); leave it empty for none.
 */
class ListRow(
    val key: String,
    val title: String,
    val trailing: String = "",
    val subtitle: String = "",
    val body: String = "",
    val note: String = "",
    val expanded: Boolean = false,
    val actionLabel: String? = null,
    val onClick: (() -> Unit)? = null,
    val onAction: (() -> Unit)? = null,
    /** The colour of the title's first character, its status mark; [RowTone.NONE] keeps the title as plain text. */
    val tone: RowTone = RowTone.NONE,
) {
    internal fun sameAs(o: ListRow) = title == o.title && trailing == o.trailing && subtitle == o.subtitle && body == o.body && note == o.note &&
        expanded == o.expanded && actionLabel == o.actionLabel && tone == o.tone
}

/** A `list`: give it rows, or a note for when there are none. [help] is the screen file's explanation of the list. */
class ListHandle internal constructor(
    private val adapter: ListRowAdapter,
    private val empty: TextView,
    private val defaultEmpty: String,
    val help: String?,
) {
    /** Shows [items] as the rows; with none, shows [emptyText] (the screen file's `empty` when not given) in the middle. */
    fun rows(items: List<ListRow>, emptyText: String? = null) {
        adapter.submit(items)
        empty.text = emptyText ?: defaultEmpty
        empty.visibility = if (items.isEmpty()) View.VISIBLE else View.GONE
    }
}

/** Builds the page of a `list` tab: the rows in a scrolling list on the look's page color, and the note for an empty list. */
internal object ListPane {

    fun build(context: Context, node: Node, handle: ScreenHandle): View {
        val colors = ScreenChrome.colors(context)
        val res = context.resources
        val adapter = ListRowAdapter(colors)
        val recycler = RecyclerView(context).apply {
            layoutManager = LinearLayoutManager(context)
            this.adapter = adapter
            clipToPadding = false
            setPadding(0, 0, 0, res.getDimensionPixelSize(R.dimen.app_spacing_xl))
        }
        val empty = TextView(context).apply {
            gravity = Gravity.CENTER
            setTextSize(TypedValue.COMPLEX_UNIT_PX, res.getDimension(R.dimen.app_text_size_lg))
            setTextColor(colors.hint)
            visibility = View.GONE
        }
        val frame = FrameLayout(context).apply {
            setBackgroundColor(colors.page)
            addView(recycler, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            addView(empty, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        }
        handle.lists[node.id!!] = ListHandle(adapter, empty, node.text("empty") ?: "", node.text("help"))
        return frame
    }
}

/** How much of the row's text color the touch ripple keeps. */
private const val RIPPLE_ALPHA = 0x22000000
private const val COLLAPSED_LINES = 2

internal class ListRowAdapter(private val colors: ScreenColors) : RecyclerView.Adapter<ListRowAdapter.VH>() {

    private var rows: List<ListRow> = emptyList()

    fun submit(newRows: List<ListRow>) {
        val old = rows
        val diff = DiffUtil.calculateDiff(object : DiffUtil.Callback() {
            override fun getOldListSize() = old.size
            override fun getNewListSize() = newRows.size
            override fun areItemsTheSame(a: Int, b: Int) = old[a].key == newRows[b].key
            override fun areContentsTheSame(a: Int, b: Int) = old[a].sameAs(newRows[b])
        })
        rows = newRows
        diff.dispatchUpdatesTo(this)
    }

    override fun getItemCount() = rows.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH = VH(parent.context)

    override fun onBindViewHolder(h: VH, position: Int) {
        val row = rows[position]
        h.title.text = ToneColors.mark(h.title.context, row.title, row.tone)
        h.trailing.text = row.trailing
        h.trailing.visibility = if (row.trailing.isEmpty()) View.GONE else View.VISIBLE
        h.subtitle.text = row.subtitle
        h.subtitle.visibility = if (row.subtitle.isEmpty()) View.GONE else View.VISIBLE
        h.body.text = row.body
        h.body.visibility = if (row.body.isEmpty()) View.GONE else View.VISIBLE
        h.note.text = row.note
        h.note.visibility = if (row.note.isEmpty()) View.GONE else View.VISIBLE
        h.body.maxLines = if (row.expanded) Int.MAX_VALUE else COLLAPSED_LINES
        val action = row.actionLabel
        h.action.visibility = if (row.expanded && action != null) View.VISIBLE else View.GONE
        h.action.text = action ?: ""
        h.action.setOnClickListener { row.onAction?.invoke() }
        h.itemView.isClickable = row.onClick != null
        h.itemView.setOnClickListener(if (row.onClick == null) null else View.OnClickListener { row.onClick?.invoke() })
    }

    inner class VH(context: Context) : RecyclerView.ViewHolder(LinearLayout(context)) {
        val title = TextView(context)
        val trailing = TextView(context)
        val subtitle = TextView(context)
        val body = TextView(context)
        val note = TextView(context)
        val action = TextView(context)

        init {
            val res = context.resources
            fun size(v: TextView, dimen: Int) = v.setTextSize(TypedValue.COMPLEX_UNIT_PX, res.getDimension(dimen))
            val column = itemView as LinearLayout
            column.orientation = LinearLayout.VERTICAL
            column.layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            val side = res.getDimensionPixelSize(R.dimen.app_spacing_xl)
            val vertical = res.getDimensionPixelSize(R.dimen.app_spacing_md)
            column.setPadding(side, vertical, side, 0)
            // The row keeps its touch ripple; only the surface under it and the text colors follow the look.
            column.background = RippleDrawable(ColorStateList.valueOf((colors.body and 0x00FFFFFF) or RIPPLE_ALPHA), ColorDrawable(colors.row), null)

            size(title, R.dimen.app_text_size_md); title.typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD); title.setTextColor(colors.title)
            size(trailing, R.dimen.app_text_size_sm); trailing.setTextColor(colors.hint)
            size(subtitle, R.dimen.app_text_size_xs); subtitle.typeface = Typeface.MONOSPACE; subtitle.setTextColor(colors.hint)
            size(body, R.dimen.app_text_size_sm); body.typeface = Typeface.MONOSPACE; body.setTextColor(colors.body)
            body.ellipsize = TextUtils.TruncateAt.END

            size(note, R.dimen.app_text_size_xs); note.setTextColor(context.getColor(R.color.app_warning_text))
            val head = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(title, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                addView(trailing, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                    .apply { marginStart = res.getDimensionPixelSize(R.dimen.app_spacing_md) })
            }
            column.addView(head)
            column.addView(subtitle)
            column.addView(body, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = res.getDimensionPixelSize(R.dimen.app_spacing_sm) })

            column.addView(note, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = res.getDimensionPixelSize(R.dimen.app_spacing_sm) })

            size(action, R.dimen.app_text_size_sm)
            action.setTextColor(colors.accent)
            action.gravity = Gravity.CENTER_VERTICAL
            action.compoundDrawablePadding = res.getDimensionPixelSize(R.dimen.app_spacing_sm)
            action.setCompoundDrawablesRelativeWithIntrinsicBounds(0, 0, R.drawable.ic_copy_24, 0)
            TextViewCompat.setCompoundDrawableTintList(action, ColorStateList.valueOf(colors.accent))
            val touch = res.getDimensionPixelSize(R.dimen.app_spacing_sm)
            action.setPadding(touch, res.getDimensionPixelSize(R.dimen.app_spacing_cs), touch, res.getDimensionPixelSize(R.dimen.app_spacing_cs))
            val ripple = TypedValue()
            if (context.theme.resolveAttribute(android.R.attr.selectableItemBackground, ripple, true)) action.setBackgroundResource(ripple.resourceId)
            column.addView(action, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { gravity = Gravity.END; topMargin = res.getDimensionPixelSize(R.dimen.app_spacing_sm) })

            val divider = View(context).apply { setBackgroundColor(colors.divider) }
            column.addView(divider, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, res.getDimensionPixelSize(R.dimen.app_hairline))
                .apply { topMargin = vertical })
        }
    }
}
