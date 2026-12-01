package com.eevdf.capabilities.callautoswitch

import kotlin.math.roundToInt

/**
 * Where the hover bubble sits, as pure arithmetic — no Android types, so it is unit-tested on the JVM.
 *
 * The bubble's position is stored as the CENTRE of the bubble, as fractions (0..1) of the screen width and height,
 * one pair per orientation. Converting to and from window coordinates (the top-left corner, in pixels) happens only
 * here, so the overlay, the calibration screen and the drag handler cannot disagree about it.
 */
internal object BubblePosition {

    data class Point(val x: Int, val y: Int)

    /** True when the screen is wider than tall — the orientation key for the stored fractions. */
    fun isLandscape(screenWidth: Int, screenHeight: Int): Boolean = screenWidth > screenHeight

    /** Keeps the whole bubble (a square of [sizePx]) on screen. On a screen smaller than the bubble it sits at 0. */
    fun clamp(x: Int, y: Int, screenWidth: Int, screenHeight: Int, sizePx: Int): Point =
        Point(
            x.coerceIn(0, (screenWidth - sizePx).coerceAtLeast(0)),
            y.coerceIn(0, (screenHeight - sizePx).coerceAtLeast(0)),
        )

    /** Window top-left for a stored centre fraction, clamped on screen. */
    fun topLeftFromFraction(
        xFraction: Float, yFraction: Float,
        screenWidth: Int, screenHeight: Int, sizePx: Int,
    ): Point = clamp(
        (xFraction * screenWidth).roundToInt() - sizePx / 2,
        (yFraction * screenHeight).roundToInt() - sizePx / 2,
        screenWidth, screenHeight, sizePx,
    )

    /** Centre fraction (0..1) for a window top-left. The reverse of [topLeftFromFraction]. */
    fun fractionFromTopLeft(
        x: Int, y: Int,
        screenWidth: Int, screenHeight: Int, sizePx: Int,
    ): Pair<Float, Float> {
        if (screenWidth <= 0 || screenHeight <= 0) return Pair(0f, 0f)
        val fx = ((x + sizePx / 2f) / screenWidth).coerceIn(0f, 1f)
        val fy = ((y + sizePx / 2f) / screenHeight).coerceIn(0f, 1f)
        return Pair(fx, fy)
    }

    /** Centre fraction for a raw touch point on the screen (what the calibration screen stores). */
    fun fractionFromPoint(rawX: Float, rawY: Float, screenWidth: Int, screenHeight: Int): Pair<Float, Float> {
        if (screenWidth <= 0 || screenHeight <= 0) return Pair(0f, 0f)
        return Pair((rawX / screenWidth).coerceIn(0f, 1f), (rawY / screenHeight).coerceIn(0f, 1f))
    }

    /** Where an orientation that has never been set puts the bubble: the right edge, vertically centred. */
    fun defaultTopLeft(screenWidth: Int, screenHeight: Int, sizePx: Int, marginPx: Int): Point = clamp(
        screenWidth - sizePx - marginPx,
        (screenHeight - sizePx) / 2,
        screenWidth, screenHeight, sizePx,
    )
}
