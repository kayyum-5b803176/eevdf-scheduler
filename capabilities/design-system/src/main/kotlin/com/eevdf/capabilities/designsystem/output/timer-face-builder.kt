package com.eevdf.capabilities.designsystem.output

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Typeface
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.ColorRes
import androidx.annotation.DimenRes
import androidx.annotation.IdRes
import androidx.core.content.ContextCompat
import com.eevdf.capabilities.designsystem.R
import com.eevdf.capabilities.designsystem.entities.Chrome
import com.eevdf.capabilities.designsystem.screens.CardDef
import com.eevdf.capabilities.designsystem.screens.CardNode
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView

/** What the timer card file names that only the timer card's own module can resolve: its view ids. */
interface FaceHost {
    @IdRes fun id(name: String): Int
}

/** The strips Bootstrap puts above and below the face, kept on the face so the density code can line them up with the card's edges. */
internal class FaceEdges(val strips: List<View>, val rules: List<View>, val head: View, val footer: View)

/**
 * Builds the running-timer face of the card above the task list from its card file (assets/cards/timer.card.yaml). The file says
 * which parts there are; this says how each kind of part is drawn, from dimens.xml and colors.xml and, for every look but
 * Material 2, from the look. Material 2 is drawn as view_timer_card.xml drew it (a dark card, white text). The other looks draw the
 * face on their own surface, in their own text colors, with the strip as thick as their task bars; Bootstrap also puts the head in a
 * tinted strip and the buttons in a footer. The views keep the ids the XML face had, so TimerCardView binds them as before.
 *
 * [onState] is true for a face that sits on the card's state color (the red alarm face): its text stays white and its colors stay
 * the app's in every look; only its shape, strip and arrangement come from the look.
 *
 * Built once per look, by TimerCardView, never per tick.
 */
class TimerFaceBuilder(private val def: CardDef, private val host: FaceHost, private val onState: Boolean = false) {

    fun build(context: Context): LinearLayout {
        val look = Look(context)
        val themed = look.spec.chrome != Chrome.PLAIN && !onState   // whether the colors are the look's
        val root = LinearLayout(context).apply {
            id = host.id(def.id)
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            clipToPadding = false
            val pad = look.px(R.dimen.app_card_padding_md)
            setPadding(pad, pad, pad, pad)
        }
        val views = HashMap<String, View>()
        for (part in def.parts) root.addView(make(part, context, look, themed, views), params(part, look))
        if (look.spec.chrome == Chrome.HEADER_STRIP) bootstrap(root, views, look, context)
        TimerFaceStyler.alignEdges(root, root.paddingLeft)
        return root
    }

    private fun make(n: CardNode, context: Context, look: Look, themed: Boolean, views: MutableMap<String, View>): View {
        val view: View = when (n.type) {
            "row" -> LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = if (n.role == "buttons") Gravity.CENTER else Gravity.CENTER_VERTICAL
                addParts(n, context, look, themed, views)
            }
            "stack" -> LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addParts(n, context, look, themed, views)
            }
            "text" -> textView(n, context, look, themed)
            "strip" -> LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                // A round look rounds the strip's two outer ends only; the joins between its segments stay square.
                if (TaskCardStyler.barRounded(look.spec.chrome)) {
                    clipToOutline = true
                    outlineProvider = object : ViewOutlineProvider() {
                        override fun getOutline(view: View, outline: Outline) { outline.setRoundRect(0, 0, view.width, view.height, view.height / 2f) }
                    }
                }
            }
            "button" -> button(n, context, look, themed)
            else -> View(context)
        }
        if (n.id != null) view.id = host.id(n.id)
        views[n.id ?: "#${n.type}-${n.role}"] = view
        view.visibility = when (n.start) { "gone" -> View.GONE; "invisible" -> View.INVISIBLE; else -> View.VISIBLE }
        return view
    }

    private fun LinearLayout.addParts(n: CardNode, context: Context, look: Look, themed: Boolean, views: MutableMap<String, View>) {
        for (child in n.items) addView(make(child, context, look, themed, views), params(child, look))
    }

    private fun color(context: Context, @ColorRes id: Int) = ContextCompat.getColor(context, id)

    /** The text colour on a timer card colour the person picked (white or dark, by contrast), or null when the card keeps its own. */
    private fun ink(context: Context): Int? = ThemeColors.timer(context)?.let { ThemeColors.on(context, it) }

    private fun textView(n: CardNode, context: Context, look: Look, themed: Boolean): TextView = TextView(context).apply {
        when (n.role) {
            "title" -> {
                look.size(this, R.dimen.app_text_size_lg)
                setTextColor(ink(context) ?: if (themed) look.p.text else color(context, android.R.color.white))
                typeface = Typeface.create(MEDIUM, Typeface.NORMAL)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }
            "priority" -> {
                look.size(this, R.dimen.app_text_size_sm)
                setTextColor(ink(context)?.let { (it and 0x00FFFFFF) or INK_SOFT } ?: if (themed) look.p.muted else color(context, R.color.app_white_67))
            }
            "alert", "notes" -> {   // the red face's second line: one line for an alert, two for the wake's notes
                look.size(this, R.dimen.app_text_size_sm)
                setTextColor(color(context, R.color.app_red_lt))
                maxLines = if (n.role == "notes") 2 else 1
                ellipsize = TextUtils.TruncateAt.END
            }
            else -> {   // clock
                look.size(this, R.dimen.app_text_size_cl)
                setTextColor(ink(context) ?: if (themed) look.p.text else color(context, android.R.color.white))
                typeface = Typeface.MONOSPACE
            }
        }
    }

    private fun button(n: CardNode, context: Context, look: Look, themed: Boolean): MaterialButton {
        val white = color(context, android.R.color.white)
        val b = if (n.role == "outlined") MaterialButton(context, null, com.google.android.material.R.attr.materialButtonOutlinedStyle) else MaterialButton(context)
        b.text = n.label
        when (n.role) {
            "outlined" -> {
                b.backgroundTintList = ColorStateList.valueOf(Color.TRANSPARENT)
                b.setTextColor(ink(context) ?: if (themed) look.p.text else white)
                b.strokeColor = ColorStateList.valueOf(ink(context) ?: if (themed) look.p.divider else white)
            }
            "filled" -> {
                b.backgroundTintList = ColorStateList.valueOf(color(context, R.color.timerGreen))   // the card sets Start or Pause's own tint per render
                b.setTextColor(white)
            }
            else -> {   // tonal: INT. The card sets its text color per render.
                b.typeface = Typeface.create(MEDIUM, Typeface.NORMAL)
                b.setTextColor(color(context, R.color.app_text_label))
                b.backgroundTintList = ColorStateList.valueOf(if (themed) look.p.fieldFill else color(context, R.color.intButtonBackground))
            }
        }
        if (n.role == "light") {
            b.backgroundTintList = ColorStateList.valueOf(color(context, R.color.stopButtonBackground))
            b.setTextColor(color(context, R.color.stopButtonText))
            look.size(b, R.dimen.app_text_size_lg)
            b.typeface = Typeface.create(MEDIUM, Typeface.NORMAL)
        }
        b.cornerRadius = when {
            look.spec.chrome != Chrome.PLAIN -> look.dp(look.spec.cornerDp ?: 0)
            n.role == "light" -> look.px(R.dimen.app_stop_button_corner)
            else -> b.cornerRadius
        }
        return b
    }

    /** Where a part sits in its parent: its size and the space around it. */
    private fun params(n: CardNode, look: Look): LinearLayout.LayoutParams {
        val match = ViewGroup.LayoutParams.MATCH_PARENT
        val wrap = ViewGroup.LayoutParams.WRAP_CONTENT
        fun gap(@DimenRes id: Int) = look.px(id)
        return when {
            n.type == "row" && n.role == "buttons" -> LinearLayout.LayoutParams(match, wrap).apply { topMargin = gap(R.dimen.app_spacing_lg) }
            n.type == "row" -> LinearLayout.LayoutParams(match, wrap)
            n.type == "strip" -> LinearLayout.LayoutParams(match, gap(stripDimen(look))).apply { topMargin = gap(R.dimen.app_spacing_md) }
            n.type == "stack" && !n.fill -> LinearLayout.LayoutParams(match, wrap)
            n.fill -> LinearLayout.LayoutParams(0, wrap, 1f).apply {
                if (n.type == "button") { marginStart = gap(R.dimen.app_spacing_sm); marginEnd = gap(R.dimen.app_spacing_sm) }
            }
            n.type == "button" && n.role == "light" -> LinearLayout.LayoutParams(match, wrap)
            n.type == "button" && n.role == "outlined" -> LinearLayout.LayoutParams(wrap, wrap).apply { marginEnd = gap(R.dimen.app_spacing_md) }
            n.type == "button" -> LinearLayout.LayoutParams(wrap, wrap).apply { marginStart = gap(R.dimen.app_spacing_md) }
            n.role == "clock" -> LinearLayout.LayoutParams(wrap, wrap).apply { marginStart = gap(R.dimen.app_spacing_xl) }
            else -> LinearLayout.LayoutParams(wrap, wrap)
        }
    }

    /** The strip is as thick as the look's task bars; Material 2 keeps the thickness the XML face had. */
    @DimenRes private fun stripDimen(look: Look): Int =
        if (look.spec.chrome == Chrome.PLAIN) R.dimen.app_phase_strip else TaskCardStyler.barDimen(look.spec.chrome)

    /**
     * Bootstrap: the head row in a tinted strip and the button row in a footer, both running edge to edge across the card with a
     * hairline between them and the body. Their sides are kept in line with the card's edges by [TimerFaceStyler.alignEdges].
     */
    private fun bootstrap(root: LinearLayout, views: Map<String, View>, look: Look, context: Context) {
        val head = views["#row-head"] ?: views["#stack-names"] ?: return
        val buttons = views["#row-buttons"] ?: return
        val match = ViewGroup.LayoutParams.MATCH_PARENT
        val wrap = ViewGroup.LayoutParams.WRAP_CONTENT
        val padV = look.px(R.dimen.app_spacing_md)
        val stripColor = ThemeColors.timer(context) ?: if (onState) color(context, R.color.expiredStripBackground) else look.p.header
        val ruleColor = ink(context)?.let { (it and 0x00FFFFFF) or INK_SOFT } ?: if (onState) color(context, R.color.expiredRule) else look.p.divider
        fun rule() = View(context).apply { setBackgroundColor(ruleColor) }
        fun ruleParams() = LinearLayout.LayoutParams(match, look.px(R.dimen.app_hairline))
        root.removeView(head)
        root.removeView(buttons)
        val headStrip = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(stripColor)
            setPadding(0, padV, 0, padV)
            addView(head, LinearLayout.LayoutParams(match, wrap))
        }
        val footer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, padV, 0, padV)
            addView(buttons, LinearLayout.LayoutParams(match, wrap).apply { topMargin = 0 })
        }
        val topRule = rule()
        val bottomRule = rule()
        root.addView(headStrip, 0, LinearLayout.LayoutParams(match, wrap))
        root.addView(topRule, 1, ruleParams())
        root.addView(bottomRule, ruleParams().apply { topMargin = look.px(R.dimen.app_spacing_lg) })
        root.addView(footer, LinearLayout.LayoutParams(match, wrap))
        root.setTag(R.id.timer_face_edges, FaceEdges(listOf(headStrip, footer), listOf(topRule, bottomRule), headStrip, footer))
    }

    private companion object {
        const val MEDIUM = "sans-serif-medium"
        /** The alpha a picked card keeps for its secondary text and rules. */
        const val INK_SOFT = 0xB3000000.toInt()
    }
}

/**
 * What the timer card repaints: the card's own surface and corner for the face on show, and the edge-to-edge strips of the
 * Bootstrap face. Material 2 keeps the app's own colors; the other looks give the running timer their surface (the red of an alarm
 * or a wake stays red) and their corner, stroke and lift.
 */
object TimerFaceStyler {

    /** [stateColor] is the card's color for the face on show; [timerFace] is true for the running timer, the one face a look dresses. */
    fun paintCard(card: MaterialCardView, @ColorRes stateColor: Int, timerFace: Boolean) {
        val context = card.context
        val look = Look(context)
        if (look.spec.chrome == Chrome.PLAIN) {
            // As the other cards: the corner follows the density settings (square at the lowest level).
            card.radius = context.resources.displayMetrics.density * LayoutTokenPrefs.current(context).cornerRadiusDp
            card.setCardBackgroundColor(ThemeColors.timer(context) ?: ContextCompat.getColor(context, stateColor))
            return
        }
        ThemedChrome.shape(card, look)
        card.setCardBackgroundColor(ThemeColors.timer(context) ?: if (timerFace) look.p.surface else ContextCompat.getColor(context, stateColor))
    }

    /**
     * Lines the Bootstrap strips up with the card's edges once the density code has set the face's padding: each strip reaches the
     * card's edge on its sides, the head strip also at the top and the footer at the bottom. Does nothing for another look.
     */
    fun alignEdges(face: View, contentPadding: Int) {
        val edges = face.getTag(R.id.timer_face_edges) as? FaceEdges ?: return
        for (v in edges.strips + edges.rules) {
            val lp = v.layoutParams as? ViewGroup.MarginLayoutParams ?: continue
            lp.marginStart = -contentPadding
            lp.marginEnd = -contentPadding
            if (v === edges.head) lp.topMargin = -contentPadding
            if (v === edges.footer) lp.bottomMargin = -contentPadding
            v.layoutParams = lp
        }
        for (v in edges.strips) v.setPadding(contentPadding, v.paddingTop, contentPadding, v.paddingBottom)
    }

    /** Changes when the person picks another look, so the card knows its face must be built again. */
    fun signature(context: Context): String = TaskCardStyler.signature(context) + "-" + ThemeColors.timer(context)
}
