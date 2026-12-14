package com.eevdf.capabilities.settingsscreens

import android.content.Intent
import android.content.pm.PackageManager
import androidx.appcompat.app.AlertDialog
import com.eevdf.capabilities.designsystem.screens.ScreenActivity
import com.eevdf.capabilities.designsystem.screens.ScreenHandle
import com.eevdf.capabilities.permissions.PermissionChecker
import com.eevdf.capabilities.settingsstorage.contract.NotificationPrefs

/**
 * Notification settings screen (`assets/screens/notification.screen.yaml`).
 *
 * Two independent controls, each governing exactly one notification style:
 *
 *   • Lock Screen Overlay — full-screen style, shown while the device is locked (AlarmActivity), AOSP Clock-style.
 *   • Exclude App         — banner style, suppressed while one of the selected apps is in the foreground.
 *
 * Neither applies while the EEVDF app itself is foreground — that case is unconditional and handled entirely in
 * AlarmForegroundService.
 *
 * Permission status for these features lives in [PermissionsActivity]; this screen only owns the two preferences and nudges
 * to that screen when a prerequisite is missing. The two nudges are dialogs, built here.
 */
class NotificationSettingsActivity : ScreenActivity() {

    override val screenName = "notification"

    override fun onScreen(screen: ScreenHandle) {
        screen.toggle("lock-screen-overlay").bind(
            get = { NotificationPrefs.isLockScreenOverlayEnabled(this) },
            set = { on ->
                NotificationPrefs.setLockScreenOverlayEnabled(this, on)
                if (on && !PermissionChecker.canUseFullScreenIntent(this)) {
                    showGoToPermissionsDialog(
                        "Full-screen access needed",
                        "Lock Screen Overlay needs the \"Full screen intents\" permission to actually launch over the lock screen. Check it on the Permissions page.",
                    )
                }
            },
        )

        val exclude = screen.multichoice("exclude-app")
        exclude.summary = excludeAppSummary()
        exclude.onOpen {
            if (!PermissionChecker.hasUsageStatsPermission(this)) {
                showGoToPermissionsDialog(
                    "Usage access needed",
                    "Exclude App needs Usage Access to detect which app is in the foreground when a timer expires. Grant it on the Permissions page, then come back.",
                )
            } else {
                openExcludeAppSheet(exclude)
            }
        }
    }

    private fun showGoToPermissionsDialog(title: String, message: String) {
        AlertDialog.Builder(this)
            .setTitle(title)
            .setMessage(message)
            .setPositiveButton("Open Permissions") { _, _ ->
                startActivity(Intent(this, PermissionsActivity::class.java))
            }
            .setNegativeButton("Later", null)
            .show()
    }

    // ── Exclude App: the installed apps, chosen in the option sheet ──────────

    private data class AppInfo(val packageName: String, val label: String)

    private fun getInstalledUserApps(): List<AppInfo> =
        packageManager
            .getInstalledApplications(PackageManager.GET_META_DATA)
            .filter { ai ->
                ai.packageName != packageName &&
                packageManager.getLaunchIntentForPackage(ai.packageName) != null
            }
            .map { ai -> AppInfo(ai.packageName, ai.loadLabel(packageManager).toString()) }
            .distinctBy { it.packageName }
            .sortedBy { it.label.lowercase() }

    private fun openExcludeAppSheet(card: com.eevdf.capabilities.designsystem.screens.MultiChoiceHandle) {
        val apps = getInstalledUserApps()
        // The sheet lists names, so two apps with the same name are told apart by their package.
        val taken = apps.groupingBy { it.label }.eachCount()
        val names = apps.associate { it.packageName to if (taken.getValue(it.label) > 1) "${it.label} (${it.packageName})" else it.label }
        val byName = apps.associate { names.getValue(it.packageName) to it.packageName }
        val chosen = NotificationPrefs.getExcludeAppList(this)
        card.choose(
            options = apps.map { names.getValue(it.packageName) },
            selected = apps.filter { it.packageName in chosen }.map { names.getValue(it.packageName) }.toSet(),
        ) { now ->
            NotificationPrefs.setExcludeAppList(this, now.mapNotNull { byName[it] }.toSet())
            card.summary = excludeAppSummary()
        }
    }

    private fun excludeAppSummary(): String {
        val list = NotificationPrefs.getExcludeAppList(this)
        return if (list.isEmpty()) "No apps selected"
        else list.joinToString(", ") { pkg ->
            try {
                packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
            } catch (_: PackageManager.NameNotFoundException) { pkg }
        }
    }
}
