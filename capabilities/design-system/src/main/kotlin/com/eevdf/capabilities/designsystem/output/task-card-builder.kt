package com.eevdf.capabilities.designsystem.output

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.ClipDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.RippleDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.annotation.ColorRes
import androidx.annotation.DimenRes
import androidx.annotation.DrawableRes
import androidx.annotation.IdRes
import androidx.appcompat.widget.AppCompatImageButton
import androidx.core.content.ContextCompat
import com.eevdf.capabilities.designsystem.R
import com.eevdf.capabilities.designsystem.entities.Chrome
import com.eevdf.capabilities.designsystem.screens.CardDef
import com.eevdf.capabilities.designsystem.screens.CardNode
import com.google.android.material.card.MaterialCardView
import com.google.android.material.textview.MaterialTextView

/** What the card file names that only the screen's own module can resolve: its view ids, the pill shapes and the icons. */
interface CardHost {
    @IdRes fun id(name: String): Int
    @DrawableRes fun shape(role: String): Int
    @DrawableRes fun icon(name: String): Int
}

/**
 * Builds the task card from its card file (assets/cards/task.card.yaml). The file says which parts there are; this says how
 * each kind of part is drawn: the size, colour and spacing of every role, all from dimens.xml and colors.xml. The result is the
 * same view tree item_task.xml was, with the same ids, so the view holder and the density code (card-scale.kt) work on it as
 * before. Material 2 is drawn exactly as the layout drew it; the other looks are styled on top of this later.
 *
 * Build once per row holder (onCreateViewHolder), never per bind.
 */
class TaskCardBuilder(private val def: CardDef, private val host: CardHost) {

    private enum class In { FRAME, CONTENT, ROW, STACK }

    /** How a kind of text is drawn: its size, its colour (null keeps the view's own), and whether it is medium weight. */
    private class TextStyle(@DimenRes val size: Int, @ColorRes val color: Int?, val medium: Boolean = false, val pill: Boolean = false)

    private val text: Map<String, TextStyle> = mapOf(
        "rank" to TextStyle(R.dimen.app_text_size_md, R.color.app_text_label, medium = true),
        "title" to TextStyle(R.dimen.app_text_size_lg, R.color.app_text_title, medium = true),
        "category" to TextStyle(R.dimen.app_text_size_sm, R.color.app_text_body),
        "priority" to TextStyle(R.dimen.app_text_size_sm, null, medium = true),
        "pill-dl" to TextStyle(R.dimen.app_text_size_xs, R.color.cardBackground, medium = true, pill = true),
        "pill-rt" to TextStyle(R.dimen.app_text_size_xs, R.color.cardBackground, medium = true, pill = true),
        "pill-link" to TextStyle(R.dimen.app_text_size_xs, R.color.cardBackground, medium = true, pill = true),
        "quota" to TextStyle(R.dimen.app_text_size_xs, R.color.app_text_body),
        "slice" to TextStyle(R.dimen.app_text_size_sm, R.color.app_text_body),
        "remaining" to TextStyle(R.dimen.app_text_size_md, R.color.app_text_label, medium = true),
        "metric" to TextStyle(R.dimen.app_text_size_xs, R.color.app_text_caption),
    )

    @ColorRes private fun tone(name: String): Int = when (name) {
        "blue" -> R.color.app_blue_nd
        "violet" -> R.color.app_violet_nd
        "orange" -> R.color.app_orange_nd
        "green" -> R.color.app_green_nd
        "primary" -> R.color.colorPrimary
        else -> R.color.app_color_error
    }

    /** The gap the list leaves around every card, for the host's row layout params. */
    fun gapPx(context: Context): Int = context.resources.getDimensionPixelSize(R.dimen.app_card_gap)

    fun build(context: Context): MaterialCardView {
        val look = Look(context)
        val card = MaterialCardView(context)
        val r = context.resources
        // Material 2: the card as the App.Card style drew it. The theme's default card style adds 16dp of content padding that
        // the old layout never had, so it is switched off, as the statistics tiles do.
        card.id = host.id(def.id)
        card.radius = r.getDimension(R.dimen.app_card_corner_radius)
        card.cardElevation = r.getDimension(R.dimen.app_card_elevation)
        card.strokeWidth = r.getDimensionPixelSize(R.dimen.app_card_stroke_width)
        card.strokeColor = ContextCompat.getColor(context, R.color.app_card_stroke)
        card.setCardBackgroundColor(ContextCompat.getColor(context, R.color.cardBackground))
        card.setContentPadding(0, 0, 0, 0)
        card.useCompatPadding = false
        // The running bar and the content column side by side.
        val frame = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        val views = HashMap<String, View>()
        for (part in def.parts) frame.addView(make(part, context, look, In.FRAME, views), params(part, look, In.FRAME))
        card.addView(frame, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        val themed = look.spec.chrome != Chrome.PLAIN
        card.setTag(R.id.task_card_paint, CardPaint(themed, look.p.surface, look.dp(look.spec.elevationDp).toFloat()))
        if (themed) restyle(card, frame, views, look)
        return card
    }

    private fun make(n: CardNode, context: Context, look: Look, into: In, views: MutableMap<String, View>): View {
        val view: View = when (n.type) {
            "running" -> View(context).apply { setBackgroundColor(ContextCompat.getColor(context, R.color.colorAccent)) }
            "content" -> LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                val pad = look.px(R.dimen.app_card_padding_sm)
                setPadding(pad, pad, pad, pad)
                addParts(n, context, look, In.CONTENT, views)
            }
            "row" -> LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = when (n.role) {
                    "head" -> Gravity.CENTER_VERTICAL
                    "status" -> Gravity.END or Gravity.CENTER_VERTICAL
                    "actions" -> Gravity.END
                    else -> Gravity.NO_GRAVITY
                }
                addParts(n, context, look, In.ROW, views)
            }
            "stack" -> LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                if (n.role == "figures") gravity = Gravity.END
                addParts(n, context, look, In.STACK, views)
            }
            "text" -> textView(n, context, look)
            "bar" -> ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply {
                max = 100
                progress = 0
                val quota = n.role == "quota"
                progressTintList = ColorStateList.valueOf(ContextCompat.getColor(context, if (quota) R.color.app_orange_nd else R.color.colorPrimary))
                progressBackgroundTintList = ColorStateList.valueOf(ContextCompat.getColor(context, R.color.divider))
            }
            "notice" -> LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            "action" -> AppCompatImageButton(context).apply {
                setImageResource(host.icon(n.icon!!))
                val ripple = TypedValue()
                context.theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, ripple, true)
                setBackgroundResource(ripple.resourceId)
                imageTintList = ColorStateList.valueOf(ContextCompat.getColor(context, tone(n.tone!!)))
                contentDescription = n.label
            }
            else -> View(context)   // spacer
        }
        if (n.id != null) view.id = host.id(n.id)
        // Rows and stacks without a name are found by their role (the look moves the head row and the action row).
        views[n.id ?: "#${n.type}-${n.role}"] = view
        view.visibility = when (n.start) { "gone" -> View.GONE; "invisible" -> View.INVISIBLE; else -> View.VISIBLE }
        return view
    }

    private fun LinearLayout.addParts(n: CardNode, context: Context, look: Look, into: In, views: MutableMap<String, View>) {
        for (child in n.items) addView(make(child, context, look, into, views), params(child, look, into, n.role))
    }

    private fun textView(n: CardNode, context: Context, look: Look): MaterialTextView {
        val style = text.getValue(n.role!!)
        return MaterialTextView(context).apply {
            look.size(this, style.size)
            style.color?.let { setTextColor(ContextCompat.getColor(context, it)) }
            if (style.medium) typeface = Typeface.create(MEDIUM, Typeface.NORMAL)
            if (n.role == "title") { maxLines = 1; ellipsize = TextUtils.TruncateAt.END }
            if (style.pill) {
                gravity = Gravity.CENTER
                setPadding(look.px(R.dimen.app_spacing_md), look.px(R.dimen.app_spacing_cs), look.px(R.dimen.app_spacing_md), look.px(R.dimen.app_spacing_cs))
                setBackgroundResource(host.shape(n.role))
            }
        }
    }

    /**
     * Dresses the card for a look other than Material 2: the card's shape, the text colors, the bars, the pills and the action
     * buttons, and for the looks that arrange the card differently, where the head row and the action row sit.
     */
    private fun restyle(card: MaterialCardView, frame: LinearLayout, v: Map<String, View>, look: Look) {
        val s = look.spec
        val p = look.p
        val context = card.context
        ThemedChrome.shape(card, look)

        (v["tvTaskName"] as? TextView)?.setTextColor(p.text)
        for (id in MUTED) (v[id] as? TextView)?.setTextColor(p.muted)

        // Bars: thickness, rounded or square ends, and the look's accent and track.
        val bar = when (s.chrome) {
            Chrome.HEADER_STRIP -> R.dimen.app_bar_thick
            Chrome.FLAT_TILE, Chrome.SHADOW_CARD -> R.dimen.app_bar_track
            else -> R.dimen.app_bar_notice
        }
        val rounded = s.chrome == Chrome.TONAL_CARD || s.chrome == Chrome.DIVIDED_HEADER || s.chrome == Chrome.HEADER_STRIP
        for (id in listOf("progressTask", "progressNotice")) v[id]?.let { view ->
            (view.layoutParams as? LinearLayout.LayoutParams)?.let { lp -> lp.height = look.px(bar); view.layoutParams = lp }
        }
        (v["progressTask"] as? ProgressBar)?.let {
            it.progressDrawable = barShape(if (rounded) look.px(bar) / 2f else 0f)
            it.progressTintList = ColorStateList.valueOf(p.accent)
            it.progressBackgroundTintList = ColorStateList.valueOf(p.divider)
        }
        (v["progressQuota"] as? ProgressBar)?.let {
            it.progressDrawable = barShape(if (rounded) look.px(R.dimen.app_bar_track) / 2f else 0f)
            it.progressBackgroundTintList = ColorStateList.valueOf(p.divider)   // the orange fill is the adapter's, per bind
        }

        // The pills take the card's own corner.
        val corner = look.dp(s.cornerDp ?: 0).toFloat()
        for (id in listOf("tvDlStatus", "tvRtStatus", "tvLinkBadge")) (v[id]?.background?.mutate() as? GradientDrawable)?.cornerRadius = corner

        // Action buttons: a round tonal button (Material 3), a soft square (Argon); the other looks keep the bare icon.
        if (s.chrome == Chrome.TONAL_CARD || s.chrome == Chrome.DIVIDED_HEADER) {
            for (n in def.all()) if (n.type == "action") n.id?.let { id ->
                v[id]?.background = buttonShape(look, oval = s.chrome == Chrome.TONAL_CARD, corner = corner)
            }
        }

        // Where the rows sit: only Bootstrap and Carbon arrange the card differently.
        if (s.chrome != Chrome.HEADER_STRIP && s.chrome != Chrome.FLAT_TILE) return
        val content = v["layoutCardContent"] as? LinearLayout ?: return
        val head = v["#row-head"]
        val actions = v["rowActionButtons"] ?: return
        if (s.chrome == Chrome.HEADER_STRIP && head == null) return
        val match = ViewGroup.LayoutParams.MATCH_PARENT
        val wrap = ViewGroup.LayoutParams.WRAP_CONTENT
        fun rule() = View(context).apply { setBackgroundColor(p.divider) }
        fun ruleParams() = LinearLayout.LayoutParams(match, look.px(R.dimen.app_hairline))

        // The content is lifted out of the frame and put back, with what the look adds around it, as one column.
        val at = frame.indexOfChild(content)
        frame.removeView(content)
        content.removeView(actions)
        val column = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        if (s.chrome == Chrome.HEADER_STRIP) {
            // The head row is a tinted strip across the top and the action row a footer under a hairline.
            content.removeView(head)
            val padH = look.px(R.dimen.app_card_padding_sm)
            val padV = look.px(R.dimen.app_spacing_md)
            val strip = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundColor(p.header)
                setPadding(padH, padV, padH, padV)
                addView(head, LinearLayout.LayoutParams(match, wrap))
            }
            val footer = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(padH, 0, padH, padV)
                addView(actions, LinearLayout.LayoutParams(match, wrap))
            }
            column.addView(strip, LinearLayout.LayoutParams(match, wrap))
            column.addView(rule(), ruleParams())
            column.addView(content, LinearLayout.LayoutParams(match, wrap))
            column.addView(rule(), ruleParams())
            column.addView(footer, LinearLayout.LayoutParams(match, wrap))
        } else {
            // The action row is a footer bar under a hairline, its buttons spread evenly across it.
            for (n in def.all()) when (n.type) {
                "action" -> n.id?.let { id -> v[id]?.layoutParams = LinearLayout.LayoutParams(0, look.px(R.dimen.app_btn_icon), 1f) }
                "spacer" -> v[SPACER]?.layoutParams = LinearLayout.LayoutParams(0, 0, 0f)
            }
            column.addView(content, LinearLayout.LayoutParams(match, wrap))
            column.addView(rule(), ruleParams())
            column.addView(actions, LinearLayout.LayoutParams(match, wrap))
        }
        frame.addView(column, at, LinearLayout.LayoutParams(match, wrap))
    }

    /** A progress bar's track and fill as two shapes of the same corner; the look's colors come from the bar's tints. */
    private fun barShape(radius: Float): LayerDrawable {
        fun shape() = GradientDrawable().apply { setColor(WHITE); cornerRadius = radius }
        return LayerDrawable(arrayOf(shape(), ClipDrawable(shape(), Gravity.START, ClipDrawable.HORIZONTAL))).apply {
            setId(0, android.R.id.background)
            setId(1, android.R.id.progress)
        }
    }

    private fun buttonShape(look: Look, oval: Boolean, corner: Float) = RippleDrawable(
        ColorStateList.valueOf(look.p.divider),
        GradientDrawable().apply {
            shape = if (oval) GradientDrawable.OVAL else GradientDrawable.RECTANGLE
            setColor(look.p.addon)
            if (!oval) cornerRadius = corner
        },
        null,
    )

    /** Where a part sits in its parent: its size and the space around it. The rhythm of the card lives here and nowhere else. */
    private fun params(n: CardNode, look: Look, into: In, parentRole: String? = null): LinearLayout.LayoutParams {
        val match = ViewGroup.LayoutParams.MATCH_PARENT
        val wrap = ViewGroup.LayoutParams.WRAP_CONTENT
        fun gap(@DimenRes id: Int) = look.px(id)
        val lp = when {
            n.type == "running" -> LinearLayout.LayoutParams(gap(R.dimen.app_running_bar), match)
            n.type == "content" -> LinearLayout.LayoutParams(match, wrap)
            n.type == "spacer" -> LinearLayout.LayoutParams(0, 0, 1f)
            n.type == "action" -> LinearLayout.LayoutParams(gap(R.dimen.app_btn_icon), gap(R.dimen.app_btn_icon))
            n.type == "bar" && n.role == "task" -> LinearLayout.LayoutParams(match, gap(R.dimen.app_bar_notice)).apply {
                topMargin = gap(R.dimen.app_spacing_md); bottomMargin = gap(R.dimen.app_spacing_cs)
            }
            n.type == "bar" -> LinearLayout.LayoutParams(match, gap(R.dimen.app_bar_track)).apply {
                topMargin = gap(R.dimen.app_spacing_md); bottomMargin = gap(R.dimen.app_spacing_sm)
            }
            n.type == "notice" -> LinearLayout.LayoutParams(match, gap(R.dimen.app_bar_notice)).apply {
                topMargin = gap(R.dimen.app_spacing_md); bottomMargin = gap(R.dimen.app_spacing_cs)
            }
            n.type == "row" && into == In.STACK -> LinearLayout.LayoutParams(wrap, wrap).apply { topMargin = gap(R.dimen.app_spacing_cs) }
            n.type == "row" -> LinearLayout.LayoutParams(match, wrap).apply {
                topMargin = when (n.role) { "stats" -> gap(R.dimen.app_spacing_sm); "actions" -> gap(R.dimen.app_spacing_md); else -> 0 }
            }
            n.fill -> LinearLayout.LayoutParams(0, wrap, 1f)
            else -> LinearLayout.LayoutParams(wrap, wrap)
        }
        when (n.role) {
            "rank" -> lp.marginEnd = gap(R.dimen.app_spacing_md)
            "pill-link", "figures" -> lp.marginStart = gap(R.dimen.app_spacing_md)
            "pill-rt", "quota" -> if (n.type == "text") lp.marginStart = gap(R.dimen.app_spacing_sm)
        }
        return lp
    }

    private companion object {
        const val MEDIUM = "sans-serif-medium"
        const val WHITE = 0xFFFFFFFF.toInt()
        const val SPACER = "#spacer-null"
        val MUTED = listOf("tvCategory", "tvTimeSlice", "tvVruntime", "tvVdeadline", "tvCpuShare", "tvRunCount")
    }
}
