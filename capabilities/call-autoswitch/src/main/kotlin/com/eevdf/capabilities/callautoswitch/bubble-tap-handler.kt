package com.eevdf.capabilities.callautoswitch

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * What a tap on the hover bubble DOES (v6.84.0): it flips the saved call-switch mode — green (switching on) / blue (off) — and
 * does the switch that goes with it. The flip and the switch live in [CallSwitchFlow.onBubbleTapped] (via
 * [CallSwitchHandler.onBubbleTapped], under the same lock as call events); this class only gives the short buzz and hands over.
 * [afterTap] then lets the bubble's brain republish the dot colour.
 */
internal class BubbleTapHandler(
    private val context: Context,
    private val scope: CoroutineScope,
    private val onTap: suspend () -> Unit,
    private val afterTap: suspend () -> Unit,
) {

    /** A genuine tap (not a drag): a short buzz, then the mode flip and its switch. */
    fun onBubbleTapped() {
        performHapticFeedback()
        scope.launch {
            onTap()
            afterTap()
        }
    }

    /**
     * Short confirmation buzz on a bubble tap. Uses EFFECT_CLICK (API 29+) for a crisp tick, falls back to a 40ms
     * pulse on older devices. Intentionally brief so it feels like acknowledgement, not an alarm.
     */
    private fun performHapticFeedback() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = context.getSystemService(VibratorManager::class.java)
                vm?.defaultVibrator?.let { vib ->
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        vib.vibrate(VibrationEffect.createPredefined(VibrationEffect.EFFECT_CLICK))
                    } else {
                        @Suppress("DEPRECATION")
                        vib.vibrate(40L)
                    }
                }
            } else {
                @Suppress("DEPRECATION")
                val vib = context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    vib?.vibrate(VibrationEffect.createPredefined(VibrationEffect.EFFECT_CLICK))
                } else {
                    @Suppress("DEPRECATION")
                    vib?.vibrate(40L)
                }
            }
        } catch (_: Exception) { /* Vibrator not available — silent fallback */ }
    }
}
