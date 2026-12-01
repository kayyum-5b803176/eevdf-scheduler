package com.eevdf.capabilities.callautoswitch

import android.content.Context
import android.graphics.Point
import android.view.WindowManager

/**
 * The one place the screen's size is measured, for the overlay AND the calibration screen. Calibration stores
 * fractions of this size and the overlay turns them back into pixels of this size; if the two measured differently
 * (one with the system bars, one without) every calibrated bubble would sit a little off from where it was tapped.
 */
internal object BubbleScreen {

    /** Full display bounds in pixels for the current rotation. */
    fun size(context: Context): Point {
        val bounds = context.getSystemService(WindowManager::class.java).currentWindowMetrics.bounds
        return Point(bounds.width(), bounds.height())
    }
}
