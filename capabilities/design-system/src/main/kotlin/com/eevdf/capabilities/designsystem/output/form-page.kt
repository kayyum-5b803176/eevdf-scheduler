package com.eevdf.capabilities.designsystem.output

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.text.InputType
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.widget.Toolbar
import androidx.core.content.ContextCompat
import com.eevdf.capabilities.designsystem.R
import com.eevdf.capabilities.designsystem.entities.Chrome
import com.eevdf.capabilities.designsystem.entities.EntryControl
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView

/**
 * A page of cards built in code, in the look: a toolbar over a scrolling column of cards. Each card has a title (with an `i` icon for its
 * description), then whatever its screen puts in it: fields, a message line, a button, a list of rows. The cards take the look's
 * surface, corner, border and header (a tinted strip, a hairline, or none), the fields draw as the look arranges them, and the page
 * and toolbar take the look's colors through [ScreenChrome]. Material 2 keeps the app's own colors.
 *
 * The screen decides what is in a card and what a tap does; the page only draws.
 *
 *     val page = FormPage.build(this)
 *     setContentView(page.root)
 *     setSupportActionBar(page.toolbar)
 *     val card = page.addCard("Create a fork", info = "A copy of the one you pick.")
 *     val source = card.pickerField("Fork of") { openPicker() }
 *     val create = card.button("Create fork") { create() }
 *
 * Call [applyLook] each time the screen comes to the front, so a changed look shows at once.
 */
class FormPage private constructor(private val context: Context) {

    private val look = Look(context)
    private val themed = look.spec.chrome != Chrome.PLAIN

    /** The page's root view: give it to `setContentView`. */
    val root: LinearLayout = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }

    /** The toolbar: give it to `setSupportActionBar`. */
    val toolbar: Toolbar = Toolbar(context)

    private val column = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }

    init {
        root.addView(toolbar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, look.px(R.dimen.app_actionbar_height)))
        val gap = TaskCardStyler.gapPx(context)
        column.setPadding(gap, gap, gap, gap)
        val scroll = ScrollView(context).apply { clipToPadding = false; addView(column) }
        root.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
    }

    /** Colors the page and toolbar for the saved look. Call from `onResume`, after the action bar has set the back arrow up. */
    fun applyLook() = ScreenChrome.apply(root, toolbar)

    /** Adds a card to the bottom of the page. [info] is its description, shown behind the `i` icon. */
    fun addCard(title: String, info: String? = null): FormCard {
        val card = FormCard(context, look, themed, title, info)
        val gap = TaskCardStyler.gapPx(context)
        column.addView(card.view, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = gap; bottomMargin = gap
        })
        return card
    }

    companion object {
        fun build(context: Context): FormPage = FormPage(context)
    }
}

/** How a message line reads. */
enum class LineKind { NOTE, HINT, ERROR }

/** A one-line field of a [FormCard]: its text, and the same hooks as the card fields (`set` does not report an edit). */
class FormField internal constructor(private val control: EntryControl, val view: View) {
    val text: String get() = control.text
    fun set(value: String) = control.set(value)
    var error: String?
        get() = control.error
        set(value) { control.error = value }
    fun onChange(listener: (String) -> Unit) = control.onChange(listener)
    fun focus() = control.focus()
}

/** The rows of a card's list: [setRows] replaces them, and the empty line shows while there are none. */
class FormRows internal constructor(private val context: Context, private val look: Look, private val themed: Boolean, private val host: LinearLayout, private val empty: TextView) {

    class Row(val title: String, val subtitle: String)

    fun setRows(rows: List<Row>) {
        for (i in host.childCount - 1 downTo 0) if (host.getChildAt(i) !== empty) host.removeViewAt(i)
        empty.visibility = if (rows.isEmpty()) View.VISIBLE else View.GONE
        val res = context.resources
        val titleColor = if (themed) look.p.text else ContextCompat.getColor(context, R.color.app_text_label)
        val subColor = if (themed) look.p.muted else ContextCompat.getColor(context, R.color.app_text_caption)
        for (row in rows) {
            val line = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                val v = res.getDimensionPixelSize(R.dimen.app_spacing_md)
                setPadding(0, v, 0, v)
            }
            line.addView(TextView(context).apply {
                text = row.title
                setTextSize(TypedValue.COMPLEX_UNIT_PX, res.getDimension(R.dimen.app_text_size_md))
                setTextColor(titleColor)
            })
            line.addView(TextView(context).apply {
                text = row.subtitle
                setTextSize(TypedValue.COMPLEX_UNIT_PX, res.getDimension(R.dimen.app_text_size_sm))
                setTextColor(subColor)
            })
            host.addView(line, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
    }
}

/** One card of a [FormPage]. Everything added goes to the bottom of the card. */
class FormCard internal constructor(
    private val context: Context,
    private val look: Look,
    private val themed: Boolean,
    title: String,
    info: String?,
) {
    private val res = context.resources
    private val content = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }

    internal val view: MaterialCardView = MaterialCardView(context).apply {
        if (themed) {
            ThemedChrome.shape(this, look)
        } else {
            radius = res.displayMetrics.density * LayoutTokenPrefs.current(context).cornerRadiusDp
            cardElevation = res.getDimension(R.dimen.app_card_elevation)
            strokeWidth = res.getDimensionPixelSize(R.dimen.app_card_stroke_width)
            strokeColor = ContextCompat.getColor(context, R.color.app_card_stroke)
            setCardBackgroundColor(ContextCompat.getColor(context, R.color.cardBackground))
        }
    }

    init {
        val pad = res.getDimensionPixelSize(R.dimen.app_card_padding_md)
        val chrome = look.spec.chrome
        val strip = chrome == Chrome.HEADER_STRIP
        val titleColor = if (themed) look.p.text else ContextCompat.getColor(context, R.color.app_text_label)

        val titleText = TextView(context).apply {
            text = title
            setTextSize(TypedValue.COMPLEX_UNIT_PX, res.getDimension(R.dimen.app_text_size_md))
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(titleColor)
        }
        val titleRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            val padV = if (strip || chrome == Chrome.DIVIDED_HEADER) pad else res.getDimensionPixelSize(R.dimen.app_spacing_lg)
            setPadding(pad, pad, pad, padV)
            if (strip) setBackgroundColor(look.p.header)
            addView(titleText, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            if (!info.isNullOrEmpty()) {
                val size = res.getDimensionPixelSize(R.dimen.app_btn_icon)
                addView(InfoIconView(context).apply {
                    infoText = info
                    if (themed) imageTintList = ColorStateList.valueOf(look.p.accent)
                }, LinearLayout.LayoutParams(size, size))
            }
        }
        val column = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        column.addView(titleRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        if (strip || chrome == Chrome.DIVIDED_HEADER) {
            column.addView(View(context).apply { setBackgroundColor(look.p.divider) },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, res.getDimensionPixelSize(R.dimen.app_hairline)))
        }
        content.setPadding(pad, if (strip || chrome == Chrome.DIVIDED_HEADER) pad else 0, pad, pad)
        column.addView(content, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        view.addView(column)
    }

    private fun spaced(): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = res.getDimensionPixelSize(R.dimen.app_spacing_lg)
        }

    /** A one-line text field, drawn as the look arranges it. */
    fun field(hint: String): FormField {
        val control = EntryControl()
        val field = ThemedInputs.entry(look, hint, control)
        content.addView(field, spaced())
        return FormField(control, field)
    }

    /** A field that shows a choice and calls [onTap] when touched (to open a picker); it takes no typing. */
    fun pickerField(hint: String, onTap: () -> Unit): FormField {
        val built = field(hint)
        val edit = firstEdit(built.view)
        if (edit != null) {
            edit.inputType = InputType.TYPE_NULL
            edit.isFocusable = false
            edit.isFocusableInTouchMode = false
            edit.isCursorVisible = false
            edit.setOnClickListener { onTap() }
        }
        built.view.setOnClickListener { onTap() }
        return built
    }

    private fun firstEdit(v: View): EditText? {
        if (v is EditText) return v
        if (v is ViewGroup) for (i in 0 until v.childCount) firstEdit(v.getChildAt(i))?.let { return it }
        return null
    }

    /** A line of text that starts hidden: the screen sets its text and shows it. */
    fun line(kind: LineKind): TextView {
        val color = when (kind) {
            LineKind.ERROR -> ContextCompat.getColor(context, R.color.app_color_error)
            LineKind.HINT -> if (themed) look.p.muted else ContextCompat.getColor(context, R.color.app_text_caption)
            LineKind.NOTE -> if (themed) look.p.text else ContextCompat.getColor(context, R.color.app_text_label)
        }
        val line = TextView(context).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_PX, res.getDimension(R.dimen.app_text_size_sm))
            setTextColor(color)
            visibility = View.GONE
        }
        content.addView(line, spaced())
        return line
    }

    /** A full-width button, drawn as the look wants its main action. */
    fun button(label: String, onTap: () -> Unit): MaterialButton {
        val b = MaterialButton(context).apply { text = label; setOnClickListener { onTap() } }
        ThemedChrome.button(b, main = true, look = look)
        content.addView(b, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        return b
    }

    /** A list of two-line rows with an [emptyText] shown while it has none. */
    fun rows(emptyText: String): FormRows {
        val host = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val empty = TextView(context).apply {
            text = emptyText
            setTextSize(TypedValue.COMPLEX_UNIT_PX, res.getDimension(R.dimen.app_text_size_sm))
            setTextColor(if (themed) look.p.muted else ContextCompat.getColor(context, R.color.app_text_caption))
        }
        host.addView(empty, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        content.addView(host, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        return FormRows(context, look, themed, host, empty)
    }
}
