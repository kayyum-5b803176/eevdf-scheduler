package com.eevdf.capabilities.designsystem.output

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import androidx.core.content.ContextCompat
import com.eevdf.capabilities.designsystem.R

/**
 * Global box-model debug diagram. Reached from Layout demo -> "model" tab.
 *
 * Draws the box-model metrics shared across every closed template class —
 * screen-to-card gap, the REAL rendered card-to-card gap (two stacked
 * margins, not one), corner radius, and the inner content padding shared
 * by all four card templates. Every value is read from [LayoutTokenPrefs]
 * at draw time — this diagram cannot silently go stale relative to what
 * the cards actually render, because it never hardcodes a number, only
 * reads the same live token source [CardDensity] does.
 *
 * NavCard's own row padding used to differ from the other three templates
 * (16dp/14dp horizontal/vertical vs. their shared 20dp) and was deliberately
 * excluded from this diagram for that reason. That's no longer true: Phase 3
 * of the UI-unification work folded NavCard's title-row padding into the
 * same symmetric [DesignTokens.contentPaddingDp] the other three use, so all
 * four are now genuinely one value, and this diagram represents all of them
 * without exception.
 */
class ModelDiagramView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    // Visual-only scale factor: 10dp/12dp/20dp render too small to read
    // legibly at 1:1. This multiplies pixel drawing size only — every
    // label still states the real, unscaled dp value read from the
    // resource.
    private val visualScale = 5f

    private var screenGapDp: Float = 0f
    private var cardGapDp: Float = 0f
    private var cornerRadiusDp: Float = 0f
    private var innerPaddingDp: Float = 0f

    private val density = context.resources.displayMetrics.density
    private fun dim(@androidx.annotation.DimenRes id: Int): Float = resources.getDimension(id)

    private val boxPaintScreen = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f
        pathEffect = android.graphics.DashPathEffect(floatArrayOf(10f, 8f), 0f)
    }
    private val boxPaintCard = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3f
    }
    private val boxPaintPadding = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f
    }
    private val fillContent = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.LEFT
    }
    private val valuePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.LEFT
        isFakeBoldText = true
    }

    init {
        val res = context.resources
        refresh()

        boxPaintScreen.color = ContextCompat.getColor(context, R.color.app_text_hint)
        boxPaintCard.color = ContextCompat.getColor(context, R.color.app_text_label)
        boxPaintPadding.color = ContextCompat.getColor(context, R.color.app_grey_dk)
        fillContent.color = ContextCompat.getColor(context, R.color.app_azure_lt)
        labelPaint.color = ContextCompat.getColor(context, R.color.app_text_body)
        valuePaint.color = ContextCompat.getColor(context, R.color.app_text_title)

        val labelSizePx = res.getDimension(R.dimen.app_text_size_xs)
        labelPaint.textSize = labelSizePx
        valuePaint.textSize = labelSizePx
    }

    /**
     * Re-reads [LayoutTokenPrefs] and redraws. Needed because this view only
     * read tokens once, at construction, before the Render -> Template page
     * added live slider controls (Phase 4 of the UI-unification work) — a
     * single static instance placed in XML has no other way to learn that
     * the tokens it originally read are now stale. Call after any token
     * change, and when the "model" tab becomes visible.
     */
    fun refresh() {
        val tokens = LayoutTokenPrefs.current(context)
        screenGapDp = tokens.outerMarginDp
        cardGapDp = tokens.outerMarginDp
        cornerRadiusDp = tokens.cornerRadiusDp
        innerPaddingDp = tokens.contentPaddingDp
        requestLayout()
        invalidate()
    }

    private fun dpToVisualPx(dp: Float): Float = dp * visualScale * density

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        // Height budget mirrors onDraw's actual layout: the screen box
        // occupies the top 62% of the view, plus room below it for the
        // card-to-card gap illustration (label + two stacked boxes +
        // the real gap between them). Deriving this from the same
        // density-scaled dp values onDraw uses (rather than an
        // independently-guessed constant) keeps the two in sync.
        val gapIllustrationHeight = (dim(R.dimen.app_diagram_section) + dim(R.dimen.app_spacing_lg) + dim(R.dimen.app_diagram_section) + dim(R.dimen.app_diagram_section)) + dpToVisualPx(cardGapDp)
        // screenRect.bottom = height * 0.62, so height = screenRect.bottom / 0.62;
        // screenRect.bottom must be tall enough to contain the card+padding+content
        // boxes, which together need at least screenGapDp*2 + innerPaddingDp*2
        // visual-scaled dp of vertical room, plus label line heights.
        val screenBoxContentHeight = dpToVisualPx(screenGapDp * 2 + innerPaddingDp * 2) + dim(R.dimen.app_diagram_content_min)
        val screenBoxTotal = screenBoxContentHeight / 0.62f
        val desiredHeight = (screenBoxTotal + gapIllustrationHeight).toInt()
        val width = MeasureSpec.getSize(widthMeasureSpec)
        setMeasuredDimension(width, desiredHeight)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)

        val screenGapPx = dpToVisualPx(screenGapDp)
        val innerPaddingPx = dpToVisualPx(innerPaddingDp)
        val cornerPx = dpToVisualPx(cornerRadiusDp)

        // All fixed spacing/label offsets below are expressed in real
        // device pixels via `density`, matching the box sizes above
        // (which scale the same way through dpToVisualPx) — mixing
        // raw hardcoded pixel offsets with density-scaled box sizes
        // would misalign the diagram on non-baseline-density devices.
        val edgeInset = dim(R.dimen.app_spacing_sm)
        val labelGap1 = dim(R.dimen.app_spacing_cl)
        val labelGap2 = dim(R.dimen.app_diagram_label_gap2)
        val cardTopExtra = dim(R.dimen.app_diagram_card_top)
        val paddingLabelGap = dim(R.dimen.app_spacing_cl)
        val paddingLabelOffset = dim(R.dimen.app_diagram_label_offset)
        val contentLabelOffset = dim(R.dimen.app_diagram_section)
        val gapSectionTop = dim(R.dimen.app_diagram_section)
        val gapIllustrationTop = dim(R.dimen.app_spacing_lg)
        val illustrationBoxHeight = dim(R.dimen.app_diagram_section)

        // Outer "screen" box (dashed)
        val screenRect = RectF(edgeInset, edgeInset, width - edgeInset, height * 0.62f)
        canvas.drawRoundRect(screenRect, edgeInset, edgeInset, boxPaintScreen)
        canvas.drawText("screen", screenRect.left + dim(R.dimen.app_spacing_lg), screenRect.top + labelGap1, labelPaint)
        canvas.drawText(
            "outer margin = ${screenGapDp.toInt()}dp (DesignTokens.outerMarginDp)",
            screenRect.left + dim(R.dimen.app_spacing_lg), screenRect.top + labelGap2, valuePaint
        )

        // Card box, inset by screenGapPx, drawn with the real corner radius
        val cardRect = RectF(
            screenRect.left + screenGapPx, screenRect.top + screenGapPx + cardTopExtra,
            screenRect.right - screenGapPx, screenRect.bottom - screenGapPx
        )
        canvas.drawRoundRect(cardRect, cornerPx, cornerPx, boxPaintCard)
        canvas.drawText(
            "card · corner radius ${cornerRadiusDp.toInt()}dp (DesignTokens.cornerRadiusDp)",
            cardRect.left + dim(R.dimen.app_spacing_lg), cardRect.top + labelGap1, labelPaint
        )

        // Inner padding box, inset by innerPaddingPx from the card
        val paddingRect = RectF(
            cardRect.left + innerPaddingPx, cardRect.top + innerPaddingPx + paddingLabelGap,
            cardRect.right - innerPaddingPx, cardRect.bottom - innerPaddingPx
        )
        canvas.drawRoundRect(paddingRect, edgeInset, edgeInset, boxPaintPadding)
        canvas.drawText(
            "inner padding ${innerPaddingDp.toInt()}dp (DesignTokens.contentPaddingDp — shared by all 4 card templates)",
            paddingRect.left, paddingRect.top - paddingLabelOffset, labelPaint
        )

        // Content fill
        canvas.drawRoundRect(paddingRect, edgeInset, edgeInset, fillContent)
        canvas.drawRoundRect(paddingRect, edgeInset, edgeInset, boxPaintPadding)
        canvas.drawText("content", paddingRect.centerX() - contentLabelOffset, paddingRect.centerY(), valuePaint)

        // Card-to-card gap illustration: two stacked margins, real value.
        val gapY = screenRect.bottom + gapSectionTop
        val gapPx = dpToVisualPx(cardGapDp)
        canvas.drawText(
            "card -> card gap: ${cardGapDp.toInt()}dp + ${cardGapDp.toInt()}dp = ${(cardGapDp * 2).toInt()}dp real " +
                "(two stacked DesignTokens.outerMarginDp margins — Android does not collapse margins)",
            dim(R.dimen.app_spacing_md), gapY, labelPaint
        )
        // small two-box illustration beneath the label
        val boxTop = gapY + gapIllustrationTop
        val boxW = width * 0.4f
        val box1 = RectF(dim(R.dimen.app_spacing_md), boxTop, dim(R.dimen.app_spacing_md) + boxW, boxTop + illustrationBoxHeight)
        val box2 = RectF(dim(R.dimen.app_spacing_md), box1.bottom + gapPx, dim(R.dimen.app_spacing_md) + boxW, box1.bottom + gapPx + illustrationBoxHeight)
        canvas.drawRoundRect(box1, cornerPx, cornerPx, boxPaintCard)
        canvas.drawRoundRect(box2, cornerPx, cornerPx, boxPaintCard)
    }
}
