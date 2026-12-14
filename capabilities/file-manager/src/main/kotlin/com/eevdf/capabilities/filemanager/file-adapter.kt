package com.eevdf.capabilities.filemanager

import android.graphics.Typeface
import android.util.TypedValue
import androidx.annotation.DimenRes
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import com.eevdf.capabilities.designsystem.R as DesignSystemR
import java.io.File

/**
 * The rows of the file list: an optional "up one level" row, then one row per file or folder. A row is a symbol, the
 * name, a second line (size and date, or — in search results — where it is), and a check box while selecting.
 */
class FileAdapter(
    private val onClick: (File) -> Unit,
    private val onLongClick: (File) -> Unit,
    private val onUp: () -> Unit,
) : RecyclerView.Adapter<FileAdapter.Holder>() {

    private var items: List<File> = emptyList()
    private var selected: Set<String> = emptySet()
    private var selecting = false
    private var hasUpRow = false
    private var relativeTo: File? = null

    /** [relativeTo]: show each row's folder (relative to it) instead of its size and date — for search results. */
    fun submit(items: List<File>, selected: Set<String>, selecting: Boolean, hasUpRow: Boolean, relativeTo: File?) {
        this.items = items
        this.selected = selected
        this.selecting = selecting
        this.hasUpRow = hasUpRow
        this.relativeTo = relativeTo
        notifyDataSetChanged()
    }

    class Holder(
        val root: LinearLayout,
        val icon: TextView,
        val name: TextView,
        val sub: TextView,
        val check: CheckBox,
    ) : RecyclerView.ViewHolder(root)

    override fun getItemCount(): Int = items.size + if (hasUpRow) 1 else 0

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val ctx = parent.context
        fun px(@DimenRes id: Int) = ctx.resources.getDimensionPixelSize(id)

        val icon = TextView(ctx).apply {
            FileDialogs.size(this, DesignSystemR.dimen.app_fm_text_icon)
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(px(DesignSystemR.dimen.app_fm_icon_width), ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        val name = TextView(ctx).apply {
            FileDialogs.size(this, DesignSystemR.dimen.app_fm_text_body)
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(ContextCompat.getColor(ctx, DesignSystemR.color.app_text_title))
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.MIDDLE
        }
        val sub = TextView(ctx).apply {
            FileDialogs.size(this, DesignSystemR.dimen.app_text_size_sm)
            setTextColor(ContextCompat.getColor(ctx, DesignSystemR.color.app_text_hint))
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.MIDDLE
        }
        val texts = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = px(DesignSystemR.dimen.app_spacing_md) }
            addView(name)
            addView(sub)
        }
        val check = CheckBox(ctx).apply { isClickable = false; isFocusable = false }
        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(px(DesignSystemR.dimen.app_spacing_xl), px(DesignSystemR.dimen.app_fm_row_pad_v), px(DesignSystemR.dimen.app_spacing_lg), px(DesignSystemR.dimen.app_fm_row_pad_v))
            layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            isClickable = true
            isFocusable = true
            val tv = TypedValue()
            // A foreground, so painting the row's background (selected) does not remove the touch ripple.
            if (ctx.theme.resolveAttribute(android.R.attr.selectableItemBackground, tv, true)) foreground = ContextCompat.getDrawable(ctx, tv.resourceId)
            addView(icon)
            addView(texts)
            addView(check)
        }
        return Holder(root, icon, name, sub, check)
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val ctx = holder.root.context
        if (hasUpRow && position == 0) {
            holder.icon.text = "📁"
            holder.name.text = ".."
            holder.sub.text = "Up one level"
            holder.check.visibility = View.GONE
            holder.root.setBackgroundColor(0)
            holder.root.setOnClickListener { onUp() }
            holder.root.setOnLongClickListener(null)
            return
        }
        val file = items[position - if (hasUpRow) 1 else 0]
        val isSelected = file.absolutePath in selected
        holder.icon.text = Fmt.icon(file)
        holder.name.text = file.name
        holder.sub.text = subtitle(file)
        holder.check.visibility = if (selecting) View.VISIBLE else View.GONE
        holder.check.isChecked = isSelected
        holder.root.setBackgroundColor(
            if (isSelected) ContextCompat.getColor(ctx, DesignSystemR.color.app_azure_xl) else 0
        )
        holder.root.setOnClickListener { onClick(file) }
        holder.root.setOnLongClickListener { onLongClick(file); true }
    }

    private fun subtitle(file: File): String {
        val base = relativeTo
        if (base != null) {
            val parent = file.parentFile
            val below = if (parent != null) Fmt.below(base, parent) else emptyList()
            return if (below.isEmpty()) "this folder" else below.joinToString(" › ")
        }
        val date = Fmt.dateTime(file.lastModified())
        return if (file.isDirectory) date else "${Fmt.size(file.length())} · $date"
    }
}
