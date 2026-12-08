package com.eevdf.capabilities.accessibility

import android.accessibilityservice.AccessibilityService
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.PixelFormat
import android.util.Log
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import com.eevdf.capabilities.settingsstorage.state.AutoSwitchPrefs
import kotlin.math.abs

/**
 * Owns the hover bubble's WINDOW: adding it, removing it, placing it and moving it.
 *
 * The window mechanics are quick-control's float-bubble approach (OverlayCoordinator): an accessibility overlay
 * window (no "draw over other apps" permission), not-focusable and not-touch-modal so the app underneath keeps
 * focus and its touches, a position stored as fractions of the screen per orientation and clamped on screen,
 * re-placed when the screen rotates, and every WindowManager call guarded so a refused window can never crash the
 * service.
 *
 * What the bubble LOOKS like is unchanged: the same `overlay_bubble` layout with its green / blue dot. What a tap DOES
 * is not decided here: it calls [onTap], which the service turns into the `accessibility.bubble-tapped` event; the
 * call logic (call-autoswitch) acts on it. In Draggable mode a drag moves the bubble and saves the position as a
 * fraction for the current orientation — all of that stays inside this capability.
 *
 * Everything here runs on the main thread.
 */
internal class BubbleWindowController(
    private val service: AccessibilityService,
    /** A genuine tap (not a drag). */
    private val onTap: () -> Unit,
    /** Called once per real change (appeared / went away), never on a re-check that changes nothing. */
    private val onVisibleChanged: (Boolean) -> Unit,
) {

    private val windowManager: WindowManager = service.getSystemService(WindowManager::class.java)
    private val inflater: LayoutInflater = LayoutInflater.from(service)

    private var bubbleView: View? = null
    private var bubbleParams: WindowManager.LayoutParams? = null

    /** True while a finger is dragging the bubble, so a settings write mid-drag does not yank it back. */
    private var dragging = false

    /** The dot colour: true = green (the call task is the running timer), false = blue. Set from `bubble-wanted`. */
    private var callTaskRunning = false

    val isShown: Boolean get() = bubbleView != null

    // ── show / hide ───────────────────────────────────────────────────────────

    fun show() {
        if (bubbleView != null) return

        val view = inflater.inflate(R.layout.overlay_bubble, null)
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            // FLAG_LAYOUT_IN_SCREEN: x / y are measured from the physical top-left of the screen — the same frame
            // the calibration tap and the drag use — not from below the status bar.
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        }

        applyPosition(params)
        applyDotColor(view)
        wireTouch(view, params)
        view.contentDescription = service.getString(R.string.bubble_content_description)

        try {
            windowManager.addView(view, params)
            bubbleView = view
            bubbleParams = params
            Log.d(TAG, "bubble shown at x=${params.x} y=${params.y}")
            onVisibleChanged(true)
        } catch (e: Exception) {
            Log.e(TAG, "show: windowManager.addView failed", e)
        }
    }

    fun hide() {
        dragging = false
        val view = bubbleView ?: return
        try {
            windowManager.removeView(view)
        } catch (e: Exception) {
            Log.e(TAG, "hide: windowManager.removeView failed", e)
        }
        bubbleView = null
        bubbleParams = null
        onVisibleChanged(false)
    }

    // ── live changes ──────────────────────────────────────────────────────────

    /** Moves the bubble to the position stored for the CURRENT orientation (rotation, calibration saved, drag saved). */
    fun reposition() {
        if (dragging) return
        val view = bubbleView ?: return
        val params = bubbleParams ?: return
        applyPosition(params)
        try {
            windowManager.updateViewLayout(view, params)
        } catch (e: Exception) {
            Log.e(TAG, "reposition: updateViewLayout failed", e)
        }
    }

    /** Fixed ↔ Draggable was switched: re-wire the touch handling without removing the window. */
    fun rewire() {
        val view = bubbleView ?: return
        val params = bubbleParams ?: return
        wireTouch(view, params)
    }

    /** The dot's colour follows the call logic's wish; no polling — a change arrives as a new `bubble-wanted`. */
    fun setCallTaskRunning(running: Boolean) {
        callTaskRunning = running
        applyDotColor(bubbleView)
    }

    // ── position ──────────────────────────────────────────────────────────────

    private fun bubbleSizePx(): Int = service.resources.getDimensionPixelSize(R.dimen.app_size_bubble)

    private fun dp(value: Int): Int = (value * service.resources.displayMetrics.density).toInt()

    /**
     * Places the bubble at the position stored for the current orientation. An orientation that has never been set
     * falls back to the right edge, vertically centred. A position saved by an older version (raw pixels) is
     * converted ONCE into the current orientation and then forgotten.
     */
    private fun applyPosition(params: WindowManager.LayoutParams) {
        val screen = BubbleScreen.size(service)
        val size = bubbleSizePx()
        val landscape = BubblePosition.isLandscape(screen.x, screen.y)

        val fraction = AutoSwitchPrefs.getBubbleFraction(service, landscape)
            ?: migrateLegacyPosition(landscape, screen.x, screen.y, size)

        val point = if (fraction == null) {
            BubblePosition.defaultTopLeft(screen.x, screen.y, size, dp(DEFAULT_EDGE_MARGIN_DP))
        } else {
            BubblePosition.topLeftFromFraction(fraction.first, fraction.second, screen.x, screen.y, size)
        }
        params.x = point.x
        params.y = point.y
    }

    private fun migrateLegacyPosition(landscape: Boolean, screenW: Int, screenH: Int, size: Int): Pair<Float, Float>? {
        val legacyX = AutoSwitchPrefs.getBubbleX(service)
        val legacyY = AutoSwitchPrefs.getBubbleY(service)
        if (legacyX < 0 || legacyY < 0) return null
        val fraction = BubblePosition.fractionFromTopLeft(legacyX, legacyY, screenW, screenH, size)
        AutoSwitchPrefs.setBubbleFraction(service, landscape, fraction.first, fraction.second)
        AutoSwitchPrefs.clearLegacyBubblePosition(service)
        return fraction
    }

    private fun saveCurrentPosition(params: WindowManager.LayoutParams) {
        val screen = BubbleScreen.size(service)
        val fraction = BubblePosition.fractionFromTopLeft(params.x, params.y, screen.x, screen.y, bubbleSizePx())
        AutoSwitchPrefs.setBubbleFraction(
            service, BubblePosition.isLandscape(screen.x, screen.y), fraction.first, fraction.second,
        )
    }

    // ── touch ─────────────────────────────────────────────────────────────────

    /**
     *  - Fixed:     a tap reports a tap.
     *  - Draggable: a tap (no movement) reports a tap; a drag moves the bubble and, on release, saves where it
     *               was left (as a fraction for the current orientation).
     */
    private fun wireTouch(view: View, params: WindowManager.LayoutParams) {
        view.setOnClickListener(null)
        view.setOnTouchListener(null)

        if (!AutoSwitchPrefs.isBubbleDraggable(service)) {
            view.setOnClickListener { onTap() }
            return
        }

        var initX = 0
        var initY = 0
        var initTouchX = 0f
        var initTouchY = 0f
        var moved = false

        view.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    initX = params.x
                    initY = params.y
                    initTouchX = event.rawX
                    initTouchY = event.rawY
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - initTouchX).toInt()
                    val dy = (event.rawY - initTouchY).toInt()
                    if (!moved && (abs(dx) > DRAG_THRESHOLD_PX || abs(dy) > DRAG_THRESHOLD_PX)) {
                        moved = true
                        dragging = true
                    }
                    if (moved) {
                        val screen = BubbleScreen.size(service)
                        val point = BubblePosition.clamp(initX + dx, initY + dy, screen.x, screen.y, bubbleSizePx())
                        params.x = point.x
                        params.y = point.y
                        try {
                            if (bubbleView === view) windowManager.updateViewLayout(view, params)
                        } catch (e: Exception) {
                            Log.e(TAG, "drag: updateViewLayout failed", e)
                        }
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (moved) saveCurrentPosition(params) else onTap()
                    dragging = false
                    true
                }
                MotionEvent.ACTION_CANCEL -> {
                    dragging = false
                    true
                }
                else -> false
            }
        }
    }

    // ── look ──────────────────────────────────────────────────────────────────

    /**
     * Tints the status dot — the colours are the bubble's existing ones:
     *   callTaskRunning = true  → green (#4CAF50): the call task is the active timer; a tap pauses / resumes it.
     *   callTaskRunning = false → blue  (#1565C0): another task is running (or paused); a tap switches to the call task.
     */
    private fun applyDotColor(view: View?) {
        val dot = view?.findViewById<View>(R.id.bubbleDot) ?: return
        val color = if (callTaskRunning)
            Color.parseColor("#4CAF50")
        else
            Color.parseColor("#1565C0")
        dot.backgroundTintList = ColorStateList.valueOf(color)
    }

    private companion object {
        const val TAG = "BubbleWindow"
        const val DRAG_THRESHOLD_PX = 8
        const val DEFAULT_EDGE_MARGIN_DP = 8
    }
}
