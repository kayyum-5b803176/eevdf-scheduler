package com.eevdf.capabilities.settingsscreens

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import com.eevdf.capabilities.designsystem.screens.ScreenActivity
import com.eevdf.capabilities.designsystem.screens.ScreenHandle
import com.eevdf.capabilities.designsystem.screens.StatusHandle
import com.eevdf.capabilities.permissions.PermissionChecker

/**
 * Every permission/capability the app relies on, in one place (`assets/screens/permission.screen.yaml`), backed entirely by
 * [PermissionChecker] — the same object the service uses for logging, so this screen and the service can never silently
 * disagree about what's actually granted.
 *
 * One status card per permission: its line reads "granted" or "not granted", its arrow opens the system settings page that
 * fixes it. Every one of these is only grantable through system Settings, so the state can only change while this Activity
 * is paused — it is re-read in [onResume] rather than cached.
 */
class PermissionsActivity : ScreenActivity() {

    override val screenName = "permission"

    private class Entry(val status: StatusHandle, val isGranted: () -> Boolean)

    private var entries: List<Entry> = emptyList()

    override fun onScreen(screen: ScreenHandle) {
        fun entry(id: String, isGranted: () -> Boolean, onFix: () -> Unit): Entry {
            val status = screen.status(id)
            status.onClick(onFix)
            return Entry(status, isGranted)
        }
        entries = listOf(
            entry("notifications", { PermissionChecker.hasNotificationPermission(this) }, ::openAppNotificationSettings),
            entry("full-screen-intents", { PermissionChecker.canUseFullScreenIntent(this) }, ::openFullScreenIntentSettings),
            entry("exact-alarms", { PermissionChecker.hasExactAlarmPermission(this) }, ::openExactAlarmSettings),
            entry("battery-optimization", { PermissionChecker.isIgnoringBatteryOptimizations(this) }, ::openBatteryOptimizationSettings),
            entry("usage-access", { PermissionChecker.hasUsageStatsPermission(this) }, ::openUsageAccessSettings),
            entry("overlay", { PermissionChecker.hasOverlayPermission(this) }, ::openOverlaySettings),
        )
        refresh()
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private fun refresh() {
        for (e in entries) e.status.state = if (e.isGranted()) "granted" else "not granted"
    }

    // ── Settings launchers ──────────────────────────────────────────────────

    private fun openAppNotificationSettings() {
        try {
            startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
            })
        } catch (_: Exception) {
            toastCantOpen()
        }
    }

    private fun openFullScreenIntentSettings() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return
        try {
            startActivity(Intent(
                Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT,
                Uri.parse("package:$packageName")
            ))
        } catch (_: Exception) {
            toastCantOpen()
        }
    }

    private fun openExactAlarmSettings() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        try {
            startActivity(Intent(
                Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                Uri.parse("package:$packageName")
            ))
        } catch (_: Exception) {
            toastCantOpen()
        }
    }

    private fun openBatteryOptimizationSettings() {
        try {
            startActivity(Intent(
                Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                Uri.parse("package:$packageName")
            ))
        } catch (_: Exception) {
            try {
                startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            } catch (_: Exception) {
                toastCantOpen()
            }
        }
    }

    private fun openUsageAccessSettings() {
        try {
            startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
        } catch (_: Exception) {
            toastCantOpen()
        }
    }

    private fun openOverlaySettings() {
        try {
            startActivity(Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:$packageName")
            ))
        } catch (_: Exception) {
            toastCantOpen()
        }
    }

    private fun toastCantOpen() {
        Toast.makeText(this, "Couldn't open that settings screen", Toast.LENGTH_SHORT).show()
    }
}
