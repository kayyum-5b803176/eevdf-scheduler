package com.eevdf.capabilities.callautoswitch

import android.accessibilityservice.AccessibilityService
import android.content.SharedPreferences
import android.content.res.Configuration
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityWindowInfo
import com.eevdf.capabilities.settingsstorage.state.AutoSwitchPrefs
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
 * The hover bubble's host (6.67.0): an accessibility service that draws the call bubble.
 *
 * Replaces the old overlay service. Being a bound accessibility service is what lets this app draw a
 * `TYPE_ACCESSIBILITY_OVERLAY` window without the "draw over other apps" permission and learn which app is in
 * front and whether the keyboard is up without the usage-access permission, and Android keeps an enabled
 * accessibility service alive on its own — so the bubble no longer needs a foreground-service notification.
 *
 * It only DECIDES and forwards; the window is [BubbleWindowController], the tap is [BubbleTapHandler], the rule for
 * "show or hide" is [BubbleVisibility]. It reads which app window is active and whether an input-method window is
 * present — nothing from inside any app's content — and it never performs taps or gestures.
 *
 * The bubble is shown while a call is in progress ([BubbleCallState]) and the rule allows it. Re-evaluated on:
 * a call starting or ending, a window change (debounced), a settings change, and a rotation.
 */
@AndroidEntryPoint
class BubbleAccessibilityService : AccessibilityService(), SharedPreferences.OnSharedPreferenceChangeListener {

    @Inject lateinit var bus: EventBus

    private val handler = Handler(Looper.getMainLooper())
    private val job = SupervisorJob()
    private val scope = CoroutineScope(Dispatchers.IO + job)

    /**
     * What this service knows about the timer, from the owner's events: whether any timer runs and which INT slot the
     * current task holds. Together with the call slot that is "is the call task running" — the dot's colour. Both are
     * refreshed from the owner (`timer.state-requested`) each time the bubble appears, so a process that was just created
     * for the call does not depend on having seen an earlier event.
     */
    @Volatile private var anyTimerRunning = false
    @Volatile private var currentInterruptSlot: String? = null

    private fun callTaskRunning(): Boolean {
        val slot = currentInterruptSlot ?: return false
        return anyTimerRunning && slot == AutoSwitchPrefs.getCallSlot(this)
    }

    private var controller: BubbleWindowController? = null
    private var lastEventPackage: String? = null

    private val visibilityRunnable = Runnable { applyVisibility() }

    // ── lifecycle ─────────────────────────────────────────────────────────────

    override fun onServiceConnected() {
        super.onServiceConnected()
        Log.d(TAG, "onServiceConnected")
        teardown()   // a re-connect must not leave a second set of subscriptions behind

        bus.subscribe(Topics.TIMER_RUNNING_CHANGED, SUBSCRIBER_ID) { state ->
            anyTimerRunning = state.anyTimerRunning
            handler.post { controller?.refreshDot() }
        }
        bus.subscribe(Topics.CURRENT_TASK_CHANGED, SUBSCRIBER_ID) { state ->
            currentInterruptSlot = state.interruptSlot
            handler.post { controller?.refreshDot() }
        }

        // A tap is a request to the timer owner (BubbleTapHandler); this service never touches tasks.
        val tapHandler = BubbleTapHandler(context = this, bus = bus, scope = scope)
        controller = BubbleWindowController(this, handler, tapHandler, { callTaskRunning() }) { onBubbleShown() }

        AutoSwitchPrefs.registerChangeListener(this, this)
        // The call may already be in progress (the process was just created for it): read the state now, follow it after.
        BubbleCallState.setListener { handler.post { applyVisibility() } }
        applyVisibility()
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
        BubbleCallState.setListener(null)
        AutoSwitchPrefs.unregisterChangeListener(this, this)
        bus.unsubscribeAll(SUBSCRIBER_ID)
        controller?.hide()
        controller = null
    }

    // ── show / hide decision ──────────────────────────────────────────────────

    /** Coalesces rapid window churn (app switches, the keyboard bouncing) so the bubble does not flicker. */
    private fun scheduleVisibilityUpdate() {
        // Nothing to decide while no call is on and the bubble is hidden.
        if (!BubbleCallState.active && controller?.isShown != true) return
        handler.removeCallbacks(visibilityRunnable)
        handler.postDelayed(visibilityRunnable, DEBOUNCE_MS)
    }

    private fun applyVisibility() {
        val c = controller ?: return
        val show = BubbleVisibility.shouldShow(
            callActive        = BubbleCallState.active,
            bubbleEnabled     = AutoSwitchPrefs.isBubbleEnabled(this),
            calibrating       = AutoSwitchPrefs.isBubbleCalibrating(this),
            imeVisible        = isImeWindowPresent(),
            foregroundPackage = resolveForegroundPackage(),
            ownPackage        = packageName,
            appList           = AutoSwitchPrefs.getBubbleAppList(this),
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

    /**
     * The bubble just appeared: ask the owner where things stand (so the dot is right even if no event was seen yet) and
     * announce `overlay.shown` for the call task, once per genuine show.
     */
    private fun onBubbleShown() {
        scope.launch {
            val state = bus.request(Topics.TIMER_STATE_REQUESTED, Unit, CAPABILITY_ID) ?: return@launch
            anyTimerRunning = state.running
            currentInterruptSlot = state.interruptSlot
            handler.post { controller?.refreshDot() }
            val taskId = state.taskId
            if (taskId != null && state.interruptSlot == AutoSwitchPrefs.getCallSlot(this@BubbleAccessibilityService)) {
                bus.publish(Topics.OVERLAY_SHOWN, taskId, CAPABILITY_ID)
            }
        }
    }

    // ── settings changes, applied live ────────────────────────────────────────

    override fun onSharedPreferenceChanged(prefs: SharedPreferences?, key: String?) {
        when (key) {
            AutoSwitchPrefs.KEY_BUBBLE_FX_PORTRAIT, AutoSwitchPrefs.KEY_BUBBLE_FY_PORTRAIT,
            AutoSwitchPrefs.KEY_BUBBLE_FX_LANDSCAPE, AutoSwitchPrefs.KEY_BUBBLE_FY_LANDSCAPE ->
                handler.post { controller?.reposition() }

            AutoSwitchPrefs.KEY_BUBBLE_DRAGGABLE ->
                handler.post { controller?.rewire() }

            AutoSwitchPrefs.KEY_BUBBLE_ENABLED, AutoSwitchPrefs.KEY_BUBBLE_APP_LIST,
            AutoSwitchPrefs.KEY_BUBBLE_CALIBRATING ->
                handler.post { applyVisibility() }
        }
    }

    private companion object {
        const val TAG = "BubbleAccessibility"
        const val DEBOUNCE_MS = 200L

        const val CAPABILITY_ID = "call-autoswitch"

        /** Distinct from [CAPABILITY_ID]: teardown removes only THIS service's subscriptions, not the handler's. */
        const val SUBSCRIBER_ID = "call-autoswitch.bubble"
    }
}
