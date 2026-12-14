package com.eevdf.capabilities.accessibility

import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.graphics.Color
import android.content.res.ColorStateList
import android.os.Bundle
import android.view.MotionEvent
import android.view.View
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.eevdf.capabilities.settingsstorage.contract.AutoSwitchPrefs
import com.google.android.material.button.MaterialButton

/**
 * Translucent full-screen screen for setting the hover bubble's FIXED position, one orientation per launch (the
 * calibration approach of the quick-control float bubble).
 *
 * Tap once where the bubble should sit; the preview jumps there and Save stores it — a single stray tap never
 * commits. The position is stored as a fraction of the screen (see [BubblePosition]), measured with the same
 * [BubbleScreen] the overlay uses, so what is placed here is where the bubble appears. The activity locks itself to
 * the orientation being set, so each position is captured against the screen it will be used on.
 *
 * While it is open the "calibrating" flag is set so a live bubble (only ever present during a call) steps aside.
 */
class BubbleCalibrationActivity : AppCompatActivity() {

    private lateinit var root: View
    private lateinit var preview: View
    private lateinit var saveButton: MaterialButton

    private var landscape = false
    private var pendingX = -1f
    private var pendingY = -1f

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        landscape = intent.getBooleanExtra(EXTRA_LANDSCAPE, false)
        requestedOrientation = if (landscape) ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
                               else           ActivityInfo.SCREEN_ORIENTATION_PORTRAIT

        setContentView(R.layout.activity_bubble_calibration)

        root       = findViewById(R.id.root_bubble_calibration)
        preview    = findViewById(R.id.v_bubble_preview)
        saveButton = findViewById(R.id.btn_bubble_cal_save)

        // The preview shows the bubble in the colour it has while another task runs.
        preview.findViewById<View>(R.id.bubbleDot)?.backgroundTintList =
            ColorStateList.valueOf(Color.parseColor("#1565C0"))

        findViewById<TextView>(R.id.tv_bubble_cal_instructions).text =
            if (landscape) "Landscape position\n\nTap where you want the bubble when the phone is sideways, then press Save."
            else           "Portrait position\n\nTap where you want the bubble when the phone is upright, then press Save."

        saveButton.isEnabled = false
        saveButton.setOnClickListener { save() }
        findViewById<View>(R.id.btn_bubble_cal_cancel).setOnClickListener { finish() }

        root.setOnTouchListener { _, event ->
            if (event.actionMasked == MotionEvent.ACTION_UP) placePreview(event.rawX, event.rawY)
            true
        }

        showExistingPosition()
    }

    override fun onResume() {
        super.onResume()
        AutoSwitchPrefs.setBubbleCalibrating(this, true)
    }

    override fun onPause() {
        super.onPause()
        AutoSwitchPrefs.setBubbleCalibrating(this, false)
    }

    private fun showExistingPosition() {
        val existing = AutoSwitchPrefs.getBubbleFraction(this, landscape) ?: return
        val screen = BubbleScreen.size(this)
        preview.post { positionPreviewAt(existing.first * screen.x, existing.second * screen.y) }
    }

    private fun placePreview(rawX: Float, rawY: Float) {
        val screen = BubbleScreen.size(this)
        val fraction = BubblePosition.fractionFromPoint(rawX, rawY, screen.x, screen.y)
        pendingX = fraction.first
        pendingY = fraction.second
        positionPreviewAt(rawX, rawY)
        saveButton.isEnabled = true
    }

    /** Puts the preview's CENTRE at the screen point ([rawX], [rawY]), whatever the layer's own offset on screen is. */
    private fun positionPreviewAt(rawX: Float, rawY: Float) {
        val origin = IntArray(2)
        root.getLocationOnScreen(origin)
        // The bubble's size is a known dimension — preview.width is still 0 the first time it is made visible.
        val half = resources.getDimension(R.dimen.app_size_bubble) / 2f
        preview.visibility = View.VISIBLE
        preview.x = rawX - origin[0] - half
        preview.y = rawY - origin[1] - half
    }

    private fun save() {
        if (pendingX < 0f || pendingY < 0f) return
        AutoSwitchPrefs.setBubbleFraction(this, landscape, pendingX, pendingY)
        setResult(RESULT_OK)
        finish()
    }

    companion object {
        /** Also spelled out in AppRoutes.bubbleCalibration — keep the two in step. */
        private const val EXTRA_LANDSCAPE = "extra_landscape"

        fun intent(context: Context, landscape: Boolean): Intent =
            Intent(context, BubbleCalibrationActivity::class.java).putExtra(EXTRA_LANDSCAPE, landscape)
    }
}
