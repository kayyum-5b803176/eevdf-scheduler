package com.eevdf.capabilities.settingsstorage.state

import android.content.Context
import android.content.SharedPreferences

/**
 * Thin helpers around the "auto_switch" SharedPreferences file.
 * Keeps key names in one place and avoids scattered magic strings.
 */
object AutoSwitchPrefs {

    private const val PREFS_NAME            = "auto_switch_prefs"
    private const val KEY_CALL_ENABLED      = "call_detection_enabled"
    private const val KEY_CALL_TASK_ID      = "call_task_id"
    private const val KEY_CALL_TASK_NAME    = "call_task_name"
    private const val KEY_LAST_CALL_STATE   = "last_call_state"

    private fun prefs(ctx: Context): SharedPreferences =
        ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    // ── Call detection toggle ─────────────────────────────────────────────────

    fun isCallDetectionEnabled(ctx: Context): Boolean =
        prefs(ctx).getBoolean(KEY_CALL_ENABLED, false)

    fun setCallDetectionEnabled(ctx: Context, enabled: Boolean) {
        prefs(ctx).edit().putBoolean(KEY_CALL_ENABLED, enabled).apply()
    }

    // ── Assigned call task ────────────────────────────────────────────────────

    fun getCallTaskId(ctx: Context): String? =
        prefs(ctx).getString(KEY_CALL_TASK_ID, null)

    fun getCallTaskName(ctx: Context): String? =
        prefs(ctx).getString(KEY_CALL_TASK_NAME, null)

    fun setCallTask(ctx: Context, taskId: String, taskName: String) {
        prefs(ctx).edit()
            .putString(KEY_CALL_TASK_ID,   taskId)
            .putString(KEY_CALL_TASK_NAME, taskName)
            .apply()
    }

    fun clearCallTask(ctx: Context) {
        prefs(ctx).edit()
            .remove(KEY_CALL_TASK_ID)
            .remove(KEY_CALL_TASK_NAME)
            .apply()
    }

    // ── Last known phone state (persisted for transition detection) ───────────

    fun getLastCallState(ctx: Context): String? =
        prefs(ctx).getString(KEY_LAST_CALL_STATE, null)

    fun saveLastCallState(ctx: Context, state: String) {
        prefs(ctx).edit().putString(KEY_LAST_CALL_STATE, state).apply()
    }

    // ── Call slot ─────────────────────────────────────────────────────────────
    //
    // Replaces the old KEY_CALL_TASK_ID / KEY_CALL_TASK_NAME approach.
    // Instead of storing a specific task ID (which becomes stale when INT-A's
    // task changes), we store the SLOT ("A" or "B").  At call time the service
    // looks up whichever interrupt task currently occupies that slot, so
    // re-assigning INT-A in the task list flows through automatically.

    private const val KEY_CALL_SLOT = "call_slot"

    fun getCallSlot(ctx: Context): String? =
        prefs(ctx).getString(KEY_CALL_SLOT, null)

    fun setCallSlot(ctx: Context, slot: String) {
        prefs(ctx).edit().putString(KEY_CALL_SLOT, slot).apply()
    }

    fun clearCallSlot(ctx: Context) {
        prefs(ctx).edit().remove(KEY_CALL_SLOT).apply()
    }

    // ── Quick Switch ──────────────────────────────────────────────────────────

    private const val KEY_QUICK_SWITCH = "quick_switch_enabled"

    /**
     * Since 6.68.0 this only gates the HOVER BUBBLE (its settings appear, and the bubble can show, when it is on).
     * Switching tasks for a phone call no longer depends on it: the call handler asks the timer owner over the event bus,
     * and the owner answers with or without a screen, so a call switches the task either way.
     *
     * (Before 6.68.0: true → a background service switched tasks; false → the switch happened only while the app was
     * open. That service is gone.)
     */
    fun isQuickSwitchEnabled(ctx: Context): Boolean =
        prefs(ctx).getBoolean(KEY_QUICK_SWITCH, false)

    fun setQuickSwitchEnabled(ctx: Context, enabled: Boolean) {
        prefs(ctx).edit().putBoolean(KEY_QUICK_SWITCH, enabled).apply()
    }

    // ── Hover bubble ──────────────────────────────────────────────────────────

    const val KEY_BUBBLE_ENABLED   = "bubble_enabled"
    const val KEY_BUBBLE_DRAGGABLE = "bubble_draggable"
    const val KEY_BUBBLE_APP_LIST  = "bubble_app_list"   // Set<String> of package names
    private const val KEY_BUBBLE_X         = "bubble_x"
    private const val KEY_BUBBLE_Y         = "bubble_y"

    fun isBubbleEnabled(ctx: Context): Boolean =
        prefs(ctx).getBoolean(KEY_BUBBLE_ENABLED, false)

    fun setBubbleEnabled(ctx: Context, enabled: Boolean) {
        prefs(ctx).edit().putBoolean(KEY_BUBBLE_ENABLED, enabled).apply()
    }

    /** true = draggable, false = fixed at saved position */
    fun isBubbleDraggable(ctx: Context): Boolean =
        prefs(ctx).getBoolean(KEY_BUBBLE_DRAGGABLE, false)

    fun setBubbleDraggable(ctx: Context, draggable: Boolean) {
        prefs(ctx).edit().putBoolean(KEY_BUBBLE_DRAGGABLE, draggable).apply()
    }

    /**
     * Package names of apps on which the bubble should appear during a call.
     * Empty set = show on ALL apps (except EEVDF itself).
     */
    fun getBubbleAppList(ctx: Context): Set<String> =
        prefs(ctx).getStringSet(KEY_BUBBLE_APP_LIST, emptySet()) ?: emptySet()

    fun setBubbleAppList(ctx: Context, packages: Set<String>) {
        prefs(ctx).edit().putStringSet(KEY_BUBBLE_APP_LIST, packages).apply()
    }

    /**
     * LEGACY (before 6.67.0): last saved X of the bubble window in raw pixels, -1 = never saved. Pixels are neither
     * density- nor orientation-independent, so the bubble now stores fractions per orientation (see
     * [getBubbleFraction]). These two getters stay only so an old position can be migrated once.
     */
    fun getBubbleX(ctx: Context): Int = prefs(ctx).getInt(KEY_BUBBLE_X, -1)

    /** LEGACY: last saved Y in raw pixels, -1 = never saved. See [getBubbleX]. */
    fun getBubbleY(ctx: Context): Int = prefs(ctx).getInt(KEY_BUBBLE_Y, -1)

    /** Forgets the legacy pixel position once it has been migrated to a fraction. */
    fun clearLegacyBubblePosition(ctx: Context) {
        prefs(ctx).edit().remove(KEY_BUBBLE_X).remove(KEY_BUBBLE_Y).apply()
    }

    // ── Bubble position per orientation ───────────────────────────────────────

    const val KEY_BUBBLE_FX_PORTRAIT  = "bubble_fx_portrait"
    const val KEY_BUBBLE_FY_PORTRAIT  = "bubble_fy_portrait"
    const val KEY_BUBBLE_FX_LANDSCAPE = "bubble_fx_landscape"
    const val KEY_BUBBLE_FY_LANDSCAPE = "bubble_fy_landscape"
    const val KEY_BUBBLE_CALIBRATING  = "bubble_calibrating"

    /**
     * Where the bubble's CENTRE sits, as fractions (0..1) of the screen width / height, for the given orientation —
     * or null if that orientation has never been set. Fractions, not pixels, so the position survives a change of
     * density or device, and each orientation keeps its own spot.
     */
    fun getBubbleFraction(ctx: Context, landscape: Boolean): Pair<Float, Float>? {
        val p  = prefs(ctx)
        val x  = p.getFloat(if (landscape) KEY_BUBBLE_FX_LANDSCAPE else KEY_BUBBLE_FX_PORTRAIT, -1f)
        val y  = p.getFloat(if (landscape) KEY_BUBBLE_FY_LANDSCAPE else KEY_BUBBLE_FY_PORTRAIT, -1f)
        return if (x < 0f || y < 0f) null else Pair(x, y)
    }

    fun setBubbleFraction(ctx: Context, landscape: Boolean, xFraction: Float, yFraction: Float) {
        prefs(ctx).edit()
            .putFloat(if (landscape) KEY_BUBBLE_FX_LANDSCAPE else KEY_BUBBLE_FX_PORTRAIT, xFraction.coerceIn(0f, 1f))
            .putFloat(if (landscape) KEY_BUBBLE_FY_LANDSCAPE else KEY_BUBBLE_FY_PORTRAIT, yFraction.coerceIn(0f, 1f))
            .apply()
    }

    fun clearBubbleFraction(ctx: Context, landscape: Boolean) {
        prefs(ctx).edit()
            .remove(if (landscape) KEY_BUBBLE_FX_LANDSCAPE else KEY_BUBBLE_FX_PORTRAIT)
            .remove(if (landscape) KEY_BUBBLE_FY_LANDSCAPE else KEY_BUBBLE_FY_PORTRAIT)
            .apply()
    }

    /** True while the calibration screen is open: the live bubble steps aside so it is not in the way of the tap. */
    fun isBubbleCalibrating(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_BUBBLE_CALIBRATING, false)

    fun setBubbleCalibrating(ctx: Context, calibrating: Boolean) {
        prefs(ctx).edit().putBoolean(KEY_BUBBLE_CALIBRATING, calibrating).apply()
    }

    // ── Change listening (the bubble service re-applies settings live) ────────

    /** SharedPreferences keeps listeners WEAKLY: the caller must hold [listener] in a field. */
    fun registerChangeListener(ctx: Context, listener: SharedPreferences.OnSharedPreferenceChangeListener) {
        prefs(ctx).registerOnSharedPreferenceChangeListener(listener)
    }

    fun unregisterChangeListener(ctx: Context, listener: SharedPreferences.OnSharedPreferenceChangeListener) {
        prefs(ctx).unregisterOnSharedPreferenceChangeListener(listener)
    }
}
