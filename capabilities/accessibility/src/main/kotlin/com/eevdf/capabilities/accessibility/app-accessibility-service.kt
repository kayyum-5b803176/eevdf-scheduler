package com.eevdf.capabilities.accessibility

import android.accessibilityservice.AccessibilityService
import android.content.SharedPreferences
import android.content.res.Configuration
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityWindowInfo
import com.eevdf.capabilities.settingsstorage.state.AutoSwitchPrefs
import com.eevdf.kernel.eventbus.BubbleWanted
import com.eevdf.kernel.eventbus.EventBus
import com.eevdf.kernel.eventbus.Topics
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * THE app's accessibility service (6.83.0): the single "Scheduler service" line in Android's Accessibility settings.
 *
 * It does the Android work and nothing else; it knows nothing about calls, tasks or timers. Other capabilities talk to
 * it over the bus with plain data, the way they talk to `notification`:
 *
 *   • in:  `accessibility.bubble-wanted` (retained) — what the hover bubble should be right now;
 *   • out: `accessibility.bubble-tapped`, `accessibility.bubble-visible-changed` (only on a change).
 *
 * Starting by itself at every boot is the point for alarms: Android binds an enabled accessibility service on its own,
 * which creates the app process, and every process start asks the app to restore its alarms. That needs nothing here.
 *
 * For the bubble it owns the window ([BubbleWindowController]), the keyboard / app-in-front checks and the show-or-hide
 * rule ([BubbleVisibility]). It reads which app window is active and whether an input-method window is present —
 * nothing from inside any app's content — and it never performs taps or gestures. While no bubble is wanted and none is
 * on screen, window events are ignored, so an idle service costs nothing.
 */
@AndroidEntryPoint
class AppAccessibilityService : AccessibilityService(), SharedPreferences.OnSharedPreferenceChangeListener {

    @Inject lateinit var bus: EventBus

    private val handler = Handler(Looper.getMainLooper())
    private val job = SupervisorJob()
    private val scope = CoroutineScope(Dispatchers.IO + job)

    @Volatile private var wanted = BubbleWanted(wanted = false)

    private var controller: BubbleWindowController? = null
    private var lastEventPackage: String? = null

    private val visibilityRunnable = Runnable { applyVisibility() }

    // ── lifecycle ─────────────────────────────────────────────────────────────

    override fun onServiceConnected() {
        super.onServiceConnected()
        Log.d(TAG, "onServiceConnected")
        teardown()   // a re-connect must not leave a second set of subscriptions behind

        controller = BubbleWindowController(
            service = this,
            onTap = { scope.launch { bus.publish(Topics.ACCESSIBILITY_BUBBLE_TAPPED, Unit, CAPABILITY_ID) } },
            onVisibleChanged = { shown ->
                scope.launch { bus.publish(Topics.ACCESSIBILITY_BUBBLE_VISIBLE_CHANGED, shown, CAPABILITY_ID) }
            },
        )

        bus.subscribe(Topics.ACCESSIBILITY_BUBBLE_WANTED, SUBSCRIBER_ID) { w ->
            handler.post { onWanted(w) }
        }
        AutoSwitchPrefs.registerChangeListener(this, this)

        // The wish may have been published before the system connected this service (the process was just created for a
        // call): it is retained, read it now and follow the bus after.
        handler.post { onWanted(bus.getLast(Topics.ACCESSIBILITY_BUBBLE_WANTED) ?: BubbleWanted(wanted = false)) }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val e = event ?: return
        when (e.eventType) {
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> {
                e.packageName?.toString()?.takeIf { it.isNotEmpty() }?.let { lastEventPackage = it }
                scheduleVisibilityUpdate()
            }
            AccessibilityEvent.TYPE_WINDOWS_CHANGED -> scheduleVisibilityUpdate()
        }
    }

    override fun onInterrupt() {
        // Nothing to interrupt: this service produces no spoken or haptic feedback.
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        controller?.reposition()
    }

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        teardown()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        teardown()
        scope.cancel()
        super.onDestroy()
    }

    private fun teardown() {
        handler.removeCallbacksAndMessages(null)
        AutoSwitchPrefs.unregisterChangeListener(this, this)
        bus.unsubscribeAll(SUBSCRIBER_ID)
        controller?.hide()
        controller = null
    }

    // ── the wish, and the show / hide decision ────────────────────────────────

    private fun onWanted(w: BubbleWanted) {
        wanted = w
        controller?.setCallTaskRunning(w.callTaskRunning)
        applyVisibility()
    }

    /** Coalesces rapid window churn (app switches, the keyboard bouncing) so the bubble does not flicker. */
    private fun scheduleVisibilityUpdate() {
        // Nothing to decide while no bubble is wanted and none is on screen.
        if (!wanted.wanted && controller?.isShown != true) return
        handler.removeCallbacks(visibilityRunnable)
        handler.postDelayed(visibilityRunnable, DEBOUNCE_MS)
    }

    private fun applyVisibility() {
        val c = controller ?: return
        val w = wanted
        // Not wanted: no window work at all (no keyboard or app-in-front lookup).
        val show = w.wanted && BubbleVisibility.shouldShow(
            wanted            = true,
            calibrating       = AutoSwitchPrefs.isBubbleCalibrating(this),
            imeVisible        = isImeWindowPresent(),
            foregroundPackage = resolveForegroundPackage(),
            ownPackage        = packageName,
            appList           = w.onlyApps,
        )
        if (show) c.show() else c.hide()
    }

    /** The keyboard is up when an input-method window is among the current windows. */
    private fun isImeWindowPresent(): Boolean = try {
        windows.any { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD }
    } catch (e: Exception) {
        Log.e(TAG, "isImeWindowPresent failed", e)
        false
    }

    /**
     * The package of the active APPLICATION window — so this app's own overlay, the keyboard and system surfaces
     * never count as "the app in front". Falls back to the last window-state event if no window reports itself active.
     */
    private fun resolveForegroundPackage(): String? {
        val fromWindows = try {
            val app = windows.filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
            val active = app.firstOrNull { it.isActive } ?: app.firstOrNull { it.isFocused }
            val root = active?.root
            val pkg = root?.packageName?.toString()
            @Suppress("DEPRECATION")
            root?.recycle()
            pkg
        } catch (e: Exception) {
            Log.e(TAG, "resolveForegroundPackage failed", e)
            null
        }
        return fromWindows ?: lastEventPackage
    }

    // ── position / calibration settings, applied live ─────────────────────────

    override fun onSharedPreferenceChanged(prefs: SharedPreferences?, key: String?) {
        when (key) {
            AutoSwitchPrefs.KEY_BUBBLE_FX_PORTRAIT, AutoSwitchPrefs.KEY_BUBBLE_FY_PORTRAIT,
            AutoSwitchPrefs.KEY_BUBBLE_FX_LANDSCAPE, AutoSwitchPrefs.KEY_BUBBLE_FY_LANDSCAPE ->
                handler.post { controller?.reposition() }

            AutoSwitchPrefs.KEY_BUBBLE_DRAGGABLE ->
                handler.post { controller?.rewire() }

            // The calibration screen opens / closes: a live bubble steps aside and comes back.
            AutoSwitchPrefs.KEY_BUBBLE_CALIBRATING ->
                handler.post { applyVisibility() }
        }
    }

    private companion object {
        const val TAG = "AppAccessibility"
        const val DEBOUNCE_MS = 200L

        const val CAPABILITY_ID = "accessibility"

        /** Distinct from [CAPABILITY_ID]: teardown removes only THIS service's subscriptions. */
        const val SUBSCRIBER_ID = "accessibility.service"
    }
}
