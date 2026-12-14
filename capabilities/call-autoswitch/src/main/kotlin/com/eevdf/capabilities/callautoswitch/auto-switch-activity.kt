package com.eevdf.capabilities.callautoswitch

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.eevdf.capabilities.designsystem.entities.SkeletonIcon
import com.eevdf.capabilities.designsystem.output.OptionSheet
import com.eevdf.capabilities.designsystem.screens.ScreenActivity
import com.eevdf.capabilities.designsystem.screens.ScreenHandle
import com.eevdf.capabilities.designsystem.screens.ToggleHandle
import com.eevdf.capabilities.navigationroutes.AppRoutes
import com.eevdf.capabilities.settingsstorage.contract.AutoSwitchPrefs
import com.eevdf.kernel.eventbus.EventBus
import com.eevdf.kernel.eventbus.Topics
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Auto Switch (`assets/screens/auto-switch.screen.yaml`): three cards.
 *
 * Call Detection: switch plus a hamburger that chooses the call task slot (INT-A / INT-B); the line says which and whether the
 * phone permission is missing. Quick Switch: switch. Hover Bubble (shown while Quick Switch is on): switch plus three icons,
 * each with its own sheet — the Scheduler service (accessibility), the bubble position (Fixed / Draggable, and the portrait and
 * landscape spots to record), and the apps it shows on.
 */
@AndroidEntryPoint
class AutoSwitchActivity : ScreenActivity() {

    @Inject lateinit var bus: EventBus

    override val screenName = "auto-switch"

    /**
     * Whether the app's accessibility service ("Scheduler service") is switched on, as `accessibility` last answered. The
     * bubble switch and the service sheet read this; it is refreshed whenever the screen comes back.
     */
    private var accessibilityEnabled = false

    private lateinit var callCard: ToggleHandle
    private lateinit var quickCard: ToggleHandle
    private lateinit var bubbleCard: ToggleHandle

    /** The open Position sheet, redrawn when we come back from a calibration screen; null when none is open. */
    private var positionSheet: OptionSheet.ActionSheetHandle? = null

    private data class AppInfo(val packageName: String, val label: String)

    private val requestPhonePermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            AutoSwitchPrefs.setCallDetectionEnabled(this, true)
            callCard.checked = true
        } else {
            callCard.checked = false
            showDeniedDialog("Phone permission denied",
                "Call Detection is disabled. Grant the permission in App Settings.")
        }
        refreshCall()
    }

    /** Launched when we redirect to Android's Accessibility settings. */
    private val accessibilitySettingsResult = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { refreshAccessibility() }

    override fun onScreen(screen: ScreenHandle) {
        callCard = screen.toggle("call-detection")
        quickCard = screen.toggle("quick-switch")
        bubbleCard = screen.toggle("bubble")

        // ── Call Detection ──
        callCard.bind({ AutoSwitchPrefs.isCallDetectionEnabled(this) }) { checked -> onCallChanged(checked) }
        callCard.onMenu { chooseCallSlot() }

        // ── Quick Switch ──
        quickCard.bind({ AutoSwitchPrefs.isQuickSwitchEnabled(this) }) { checked ->
            AutoSwitchPrefs.setQuickSwitchEnabled(this, checked)
            // Turning Quick Switch off also turns the bubble off, so its service does not start on the next call.
            if (!checked && AutoSwitchPrefs.isBubbleEnabled(this)) {
                AutoSwitchPrefs.setBubbleEnabled(this, false)
                bubbleCard.checked = false
            }
        }

        // ── Hover Bubble ──
        // The bubble is drawn by an accessibility service, which only the user can switch on.
        bubbleCard.bind({ AutoSwitchPrefs.isBubbleEnabled(this) }) { checked ->
            if (checked && !accessibilityEnabled) {
                bubbleCard.checked = false
                showAccessibilityDialog()
            } else {
                AutoSwitchPrefs.setBubbleEnabled(this, checked)
            }
        }
        bubbleCard.onIcon(SkeletonIcon.ACCESSIBILITY) { showServiceSheet() }
        bubbleCard.onIcon(SkeletonIcon.MOVE) { showPositionSheet() }
        bubbleCard.onIcon(SkeletonIcon.APPS) { showAppsSheet() }

        refreshCall()
        refreshBubble()
    }

    override fun onResume() {
        super.onResume()
        // The user may have granted a permission in Settings, or recorded a bubble spot, while we were away.
        refreshCall()
        refreshBubble()
        positionSheet?.refresh()
        refreshAccessibility()
    }

    // ── Call detection ────────────────────────────────────────────────────────

    private fun onCallChanged(checked: Boolean) {
        if (!checked) {
            AutoSwitchPrefs.setCallDetectionEnabled(this, false)
            refreshCall()
            return
        }
        when {
            hasPhonePermission() -> {
                AutoSwitchPrefs.setCallDetectionEnabled(this, true)
                refreshCall()
            }
            // Stays off until the permission is granted.
            shouldShowRequestPermissionRationale(Manifest.permission.READ_PHONE_STATE) -> {
                callCard.checked = false
                showPhonePermRationale()
            }
            else -> {
                callCard.checked = false
                requestPhonePermission.launch(Manifest.permission.READ_PHONE_STATE)
            }
        }
    }

    private fun callSlotLabel(): String = if (AutoSwitchPrefs.getCallSlot(this) == "B") SLOT_B else SLOT_A

    private fun chooseCallSlot() {
        OptionSheet.show(this, listOf(SLOT_A, SLOT_B), callSlotLabel(), { picked ->
            AutoSwitchPrefs.setCallSlot(this, if (picked == SLOT_B) "B" else "A")
            refreshCall()
        })
    }

    private fun refreshCall() {
        val enabled = AutoSwitchPrefs.isCallDetectionEnabled(this)
        if (callCard.checked != enabled) callCard.checked = enabled
        callCard.detail = if (enabled && !hasPhonePermission()) "phone not allowed" else "task ${callSlotLabel()}"
    }

    // ── Hover bubble ──────────────────────────────────────────────────────────

    private fun refreshBubble() {
        val enabled = AutoSwitchPrefs.isBubbleEnabled(this)
        if (bubbleCard.checked != enabled) bubbleCard.checked = enabled
        val position = if (AutoSwitchPrefs.isBubbleDraggable(this)) "draggable" else "fixed"
        val apps = AutoSwitchPrefs.getBubbleAppList(this).size
        bubbleCard.detail = "$position · " + when (apps) {
            0 -> "all apps"
            1 -> "1 app"
            else -> "$apps apps"
        }
    }

    /** Service icon: whether the accessibility service is on, and a way to set it up. */
    private fun showServiceSheet() {
        OptionSheet.showStatus(
            this,
            label = "Scheduler service",
            value = if (accessibilityEnabled) "enabled" else "not enabled",
            note = "Draws the bubble, and lets Android start the app after a restart. " +
                if (accessibilityEnabled) "It is on."
                else "Turn it on in Accessibility settings.",
            buttonLabel = if (accessibilityEnabled) null else "Set up",
        ) { showAccessibilityDialog() }
    }

    /** Position icon: Fixed or Draggable, and (for Fixed) where the bubble sits in portrait and in landscape. */
    private fun showPositionSheet() {
        positionSheet = OptionSheet.showChoiceActions(
            this,
            options = listOf(POS_FIXED, POS_DRAGGABLE),
            selected = { if (AutoSwitchPrefs.isBubbleDraggable(this)) POS_DRAGGABLE else POS_FIXED },
            onPick = { picked ->
                AutoSwitchPrefs.setBubbleDraggable(this, picked == POS_DRAGGABLE)
                refreshBubble()
            },
            rows = { listOf(spotRow("Portrait", landscape = false), spotRow("Landscape", landscape = true)) },
            onDismiss = { positionSheet = null },
        )
    }

    /** Calibrating only makes sense for the Fixed position; Draggable is placed by dragging during a call. */
    private fun spotRow(name: String, landscape: Boolean): OptionSheet.ActionRow {
        val draggable = AutoSwitchPrefs.isBubbleDraggable(this)
        val detail = when {
            draggable -> "not used"
            AutoSwitchPrefs.getBubbleFraction(this, landscape) != null -> "set"
            else -> "not set"
        }
        return OptionSheet.ActionRow(
            name = name, detail = detail, marked = false,
            canRecord = !draggable, canClear = false,
            onRecord = { startActivity(AppRoutes.bubbleCalibration(this, landscape)) },
            onClear = {},
            showMark = false, showClear = false,
        )
    }

    /** Apps icon: tick the apps the bubble shows on; nothing ticked means all apps. Saved at every tick. */
    private fun showAppsSheet() {
        val apps = getInstalledUserApps()
        // Two apps can share a label; the package name tells them apart.
        val duplicated = apps.groupingBy { it.label }.eachCount().filterValues { it > 1 }.keys
        val shown = apps.associateBy { if (it.label in duplicated) "${it.label} (${it.packageName})" else it.label }
        val current = AutoSwitchPrefs.getBubbleAppList(this)
        OptionSheet.showMany(
            this,
            options = shown.keys.toList(),
            selected = shown.filterValues { it.packageName in current }.keys,
        ) { chosen ->
            AutoSwitchPrefs.setBubbleAppList(this, chosen.mapNotNull { shown[it]?.packageName }.toSet())
            refreshBubble()
        }
    }

    /** Asks `accessibility` (over the bus) whether the service is on. */
    private fun refreshAccessibility() {
        lifecycleScope.launch {
            accessibilityEnabled = bus.request(Topics.ACCESSIBILITY_STATUS_REQUESTED, Unit, "call-autoswitch") ?: false
            bubbleCard.mark(SkeletonIcon.ACCESSIBILITY, accessibilityEnabled)   // green while the service is on
        }
    }

    /**
     * Returns all installed user-visible apps, sorted by label.
     *
     * Uses [PackageManager.getInstalledApplications] rather than queryIntentActivities so the full package list is returned on
     * Android 11+ (API 30+), where queryIntentActivities is limited by package-visibility rules. The QUERY_ALL_PACKAGES
     * permission in the manifest lifts that restriction. Apps are filtered to those that have a launcher entry so purely
     * background services and libraries are excluded; EEVDF itself is always excluded. Package names are the identifiers, so
     * reinstalling an app does not require reconfiguring the list.
     */
    private fun getInstalledUserApps(): List<AppInfo> {
        return packageManager
            .getInstalledApplications(PackageManager.GET_META_DATA)
            .filter { ai ->
                ai.packageName != packageName &&
                packageManager.getLaunchIntentForPackage(ai.packageName) != null
            }
            .map { ai -> AppInfo(ai.packageName, ai.loadLabel(packageManager).toString()) }
            .distinctBy { it.packageName }
            .sortedBy { it.label.lowercase() }
    }

    // ── Permission dialogs ────────────────────────────────────────────────────

    /**
     * Prominent disclosure before sending the user to Android's Accessibility settings. States what the service does
     * and, just as plainly, what it does not do — keep it identical in substance to the service description string.
     */
    private fun showAccessibilityDialog() {
        MaterialAlertDialogBuilder(this)
            .setTitle("Turn on the Scheduler service")
            .setMessage(
                "The hover bubble is drawn by the app's Android accessibility service, \"Scheduler service\". The same service also lets " +
                "Android start the app after a restart, so your timers and wakes are set again.\n\n" +
                "While a call is in progress it:\n" +
                "• draws a small bubble above other apps, and\n" +
                "• checks which app window is in front and whether the keyboard is showing, so the bubble can hide when it would be in the way.\n\n" +
                "It does not read, store or send what is on your screen or anything you type, and it does not tap, swipe or press anything for you.\n\n" +
                "Next: Accessibility settings ▸ Scheduler service ▸ turn it on."
            )
            .setPositiveButton("Open Accessibility settings") { _, _ ->
                accessibilitySettingsResult.launch(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showPhonePermRationale() {
        MaterialAlertDialogBuilder(this)
            .setTitle("Phone Permission Required")
            .setMessage("Call Detection needs to read your phone call state to automatically " +
                        "pause and resume tasks.\n\nNo call content or phone numbers are accessed.")
            .setPositiveButton("Grant") { _, _ ->
                requestPhonePermission.launch(Manifest.permission.READ_PHONE_STATE)
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showDeniedDialog(title: String, msg: String) {
        MaterialAlertDialogBuilder(this).setTitle(title).setMessage(msg)
            .setPositiveButton("OK", null).show()
    }

    private fun hasPhonePermission(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.READ_PHONE_STATE) ==
            PackageManager.PERMISSION_GRANTED

    private companion object {
        const val SLOT_A = "INT-A"
        const val SLOT_B = "INT-B"
        const val POS_FIXED = "Fixed"
        const val POS_DRAGGABLE = "Draggable"
    }
}
