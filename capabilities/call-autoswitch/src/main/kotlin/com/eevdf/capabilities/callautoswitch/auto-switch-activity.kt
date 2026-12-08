package com.eevdf.capabilities.callautoswitch

import android.Manifest
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Bundle
import android.provider.Settings
import android.view.MenuItem
import android.view.View
import android.widget.ArrayAdapter
import android.widget.AutoCompleteTextView
import com.google.android.material.radiobutton.MaterialRadioButton
import android.widget.RadioGroup
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.Toolbar
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.eevdf.capabilities.callautoswitch.R
import com.eevdf.capabilities.navigationroutes.AppRoutes
import com.eevdf.kernel.eventbus.EventBus
import com.eevdf.kernel.eventbus.Topics
import kotlinx.coroutines.launch
import javax.inject.Inject
import com.google.android.material.button.MaterialButton
import com.google.android.material.switchmaterial.SwitchMaterial
import dagger.hilt.android.AndroidEntryPoint
import com.eevdf.capabilities.settingsstorage.state.AutoSwitchPrefs
import com.google.android.material.dialog.MaterialAlertDialogBuilder

@AndroidEntryPoint
class AutoSwitchActivity : AppCompatActivity() {

    @Inject lateinit var bus: EventBus

    /**
     * Whether the app's accessibility service ("Scheduler service") is switched on, as `accessibility` last answered. The
     * toggle and the dialog read this; it is refreshed whenever the screen comes back (see [refreshBubbleAccessibilityBadge]).
     */
    private var accessibilityEnabled = false

    // ── Call detection views ──────────────────────────────────────────────────
    private lateinit var switchCallDetection:  SwitchMaterial
    private lateinit var layoutCallTaskPicker: View
    private lateinit var actvCallSlot:        AutoCompleteTextView
    private lateinit var tvPermissionStatus:   TextView

    // ── Quick Switch views ───────────────────────────────────────────────────
    private lateinit var switchQuickSwitch:      SwitchMaterial
    private lateinit var layoutQuickSwitchOptions: View

    // ── Hover bubble views ────────────────────────────────────────────────────
    private lateinit var switchBubble:          SwitchMaterial
    private lateinit var tvAccessibilityStatus: TextView
    private lateinit var layoutBubbleOptions:   View
    private lateinit var rgBubblePosition:      RadioGroup
    private lateinit var rbFixed:               MaterialRadioButton
    private lateinit var rbDraggable:           MaterialRadioButton
    private lateinit var layoutBubbleCalibrate: View
    private lateinit var btnCalibratePortrait:  MaterialButton
    private lateinit var btnCalibrateLandscape: MaterialButton
    private lateinit var btnConfigureApps:      MaterialButton
    private lateinit var tvConfiguredApps:      TextView

    // ── Inner helper ──────────────────────────────────────────────────────────
    private data class AppInfo(val packageName: String, val label: String)

    // ── Permission launchers ──────────────────────────────────────────────────

    private val requestPhonePermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            AutoSwitchPrefs.setCallDetectionEnabled(this, true)
            applyCallToggleUi(true)
        } else {
            switchCallDetection.isChecked = false
            showDeniedDialog("Phone permission denied",
                "Call Detection is disabled. Grant the permission in App Settings.")
        }
        refreshPermissionBadge()
    }

    /** Launched when we redirect to Android's Accessibility settings. */
    private val accessibilitySettingsResult = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { refreshBubbleAccessibilityBadge() }

    // ── Lifecycle ─────────────────────────────────────────────────────────────

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_auto_switch)

        setSupportActionBar(findViewById<Toolbar>(R.id.autoSwitchToolbar))
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        supportActionBar?.title = "Auto Switch"

        bindCallViews()
        bindQuickSwitchViews()
        bindBubbleViews()
        setupSlotPicker()
    }

    override fun onResume() {
        super.onResume()
        // Refresh badges every time we return (user may have granted perms in Settings)
        refreshPermissionBadge()
        refreshBubbleAccessibilityBadge()
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (item.itemId == android.R.id.home) { finish(); return true }
        return super.onOptionsItemSelected(item)
    }

    // ── Call detection setup ──────────────────────────────────────────────────

    private fun bindCallViews() {
        switchCallDetection  = findViewById(R.id.switchCallDetection)
        layoutCallTaskPicker = findViewById(R.id.layoutCallTaskPicker)
        actvCallSlot         = findViewById(R.id.actvCallSlot)
        tvPermissionStatus   = findViewById(R.id.tvPermissionStatus)

        val enabled = AutoSwitchPrefs.isCallDetectionEnabled(this)
        switchCallDetection.isChecked = enabled
        applyCallToggleUi(enabled)
        refreshPermissionBadge()

        switchCallDetection.setOnCheckedChangeListener { _, checked ->
            if (checked) {
                when {
                    hasPhonePermission() -> {
                        AutoSwitchPrefs.setCallDetectionEnabled(this, true)
                        applyCallToggleUi(true)
                    }
                    shouldShowRequestPermissionRationale(Manifest.permission.READ_PHONE_STATE) ->
                        showPhonePermRationale()
                    else ->
                        requestPhonePermission.launch(Manifest.permission.READ_PHONE_STATE)
                }
            } else {
                AutoSwitchPrefs.setCallDetectionEnabled(this, false)
                applyCallToggleUi(false)
            }
        }
    }

    private fun setupSlotPicker() {
        val options = listOf("INT-A", "INT-B")

        // Attach the dropdown adapter — inputType="none" + focusable="false" in the
        // layout makes this a pure ExposedDropdownMenu with no keyboard involvement.
        actvCallSlot.setAdapter(
            ArrayAdapter(this, android.R.layout.simple_dropdown_item_1line, options)
        )

        // Restore saved selection.
        val savedSlot = AutoSwitchPrefs.getCallSlot(this)
        actvCallSlot.setText(if (savedSlot == "B") "INT-B" else "INT-A", false)


        actvCallSlot.setOnItemClickListener { _, _, position, _ ->
            val slot  = if (position == 1) "B" else "A"
            val label = options[position]
            AutoSwitchPrefs.setCallSlot(this, slot)
        }
    }

    private fun applyCallToggleUi(enabled: Boolean) {
        layoutCallTaskPicker.visibility = if (enabled) View.VISIBLE else View.GONE
    }

    private fun refreshPermissionBadge() {
        val granted = hasPhonePermission()
        tvPermissionStatus.text = if (granted) "Phone permission granted"
                                  else         "Phone permission not granted — tap to grant"
        tvPermissionStatus.setTextColor(
            ContextCompat.getColor(this, if (granted) android.R.color.holo_green_dark
                                          else         android.R.color.holo_red_dark)
        )
        tvPermissionStatus.setOnClickListener {
            if (!granted) requestPhonePermission.launch(Manifest.permission.READ_PHONE_STATE)
        }
    }

    // ── Quick Switch setup ───────────────────────────────────────────────────

    private fun bindQuickSwitchViews() {
        switchQuickSwitch      = findViewById(R.id.switchQuickSwitch)
        layoutQuickSwitchOptions = findViewById(R.id.layoutQuickSwitchOptions)

        val enabled = AutoSwitchPrefs.isQuickSwitchEnabled(this)
        switchQuickSwitch.isChecked = enabled
        applyQuickSwitchUi(enabled)

        switchQuickSwitch.setOnCheckedChangeListener { _, checked ->
            AutoSwitchPrefs.setQuickSwitchEnabled(this, checked)
            applyQuickSwitchUi(checked)
            // If turning off Quick Switch while bubble was enabled, also disable
            // the bubble so its service doesn't start on the next call.
            if (!checked && AutoSwitchPrefs.isBubbleEnabled(this)) {
                AutoSwitchPrefs.setBubbleEnabled(this, false)
                switchBubble.isChecked = false
                applyBubbleToggleUi(false)
            }
        }
    }

    private fun applyQuickSwitchUi(enabled: Boolean) {
        layoutQuickSwitchOptions.visibility = if (enabled) View.VISIBLE else View.GONE
    }

    // ── Hover bubble setup ────────────────────────────────────────────────────

    private fun bindBubbleViews() {
        switchBubble           = findViewById(R.id.switchBubble)
        tvAccessibilityStatus  = findViewById(R.id.tvAccessibilityStatus)
        layoutBubbleOptions    = findViewById(R.id.layoutBubbleOptions)
        rgBubblePosition       = findViewById(R.id.rgBubblePosition)
        rbFixed                = findViewById<MaterialRadioButton>(R.id.rbFixed)
        rbDraggable            = findViewById<MaterialRadioButton>(R.id.rbDraggable)
        layoutBubbleCalibrate  = findViewById(R.id.layoutBubbleCalibrate)
        btnCalibratePortrait   = findViewById(R.id.btnCalibratePortrait)
        btnCalibrateLandscape  = findViewById(R.id.btnCalibrateLandscape)
        btnConfigureApps       = findViewById(R.id.btnConfigureApps)
        tvConfiguredApps       = findViewById(R.id.tvConfiguredApps)

        // Restore saved state
        val bubbleOn = AutoSwitchPrefs.isBubbleEnabled(this)
        switchBubble.isChecked = bubbleOn
        applyBubbleToggleUi(bubbleOn)

        if (AutoSwitchPrefs.isBubbleDraggable(this)) rbDraggable.isChecked = true
        else                                          rbFixed.isChecked     = true
        applyPositionModeUi(AutoSwitchPrefs.isBubbleDraggable(this))
        refreshConfiguredAppsText()

        // Toggle — the bubble is drawn by an accessibility service, which only the user can switch on
        switchBubble.setOnCheckedChangeListener { _, checked ->
            if (checked && !accessibilityEnabled) {
                switchBubble.isChecked = false
                showAccessibilityDialog()
                return@setOnCheckedChangeListener
            }
            AutoSwitchPrefs.setBubbleEnabled(this, checked)
            applyBubbleToggleUi(checked)
        }

        // Position radio
        rgBubblePosition.setOnCheckedChangeListener { _, checkedId ->
            val draggable = checkedId == R.id.rbDraggable
            AutoSwitchPrefs.setBubbleDraggable(this, draggable)
            applyPositionModeUi(draggable)
        }

        // Fixed position: one calibration per orientation
        btnCalibratePortrait.setOnClickListener {
            startActivity(AppRoutes.bubbleCalibration(this, landscape = false))
        }
        btnCalibrateLandscape.setOnClickListener {
            startActivity(AppRoutes.bubbleCalibration(this, landscape = true))
        }

        // App list
        btnConfigureApps.setOnClickListener { showAppPickerDialog() }

        // Accessibility badge: tap to open the service switch
        tvAccessibilityStatus.setOnClickListener {
            if (!accessibilityEnabled) showAccessibilityDialog()
        }
    }

    private fun applyBubbleToggleUi(enabled: Boolean) {
        layoutBubbleOptions.visibility = if (enabled) View.VISIBLE else View.GONE
    }

    /** Calibrating only makes sense for the Fixed position; Draggable is placed by dragging during a call. */
    private fun applyPositionModeUi(draggable: Boolean) {
        layoutBubbleCalibrate.visibility = if (draggable) View.GONE else View.VISIBLE
    }

    /** Asks `accessibility` (over the bus) whether the service is on, then updates the badge. */
    private fun refreshBubbleAccessibilityBadge() {
        lifecycleScope.launch {
            val enabled = bus.request(Topics.ACCESSIBILITY_STATUS_REQUESTED, Unit, "call-autoswitch") ?: false
            accessibilityEnabled = enabled
            tvAccessibilityStatus.text = if (enabled) "Scheduler service enabled"
                                         else         "Scheduler service not enabled — tap to set up"
            tvAccessibilityStatus.setTextColor(
                ContextCompat.getColor(this@AutoSwitchActivity, if (enabled) android.R.color.holo_green_dark
                                                                else        android.R.color.holo_red_dark)
            )
        }
    }

    // ── App picker ────────────────────────────────────────────────────────────

    /**
     * Returns all installed user-visible apps, sorted by label.
     *
     * Uses [PackageManager.getInstalledApplications] rather than
     * queryIntentActivities so the full package list is returned on Android 11+
     * (API 30+), where queryIntentActivities is limited by package-visibility
     * rules and only returns a handful of system apps without explicit <queries>
     * declarations.  The QUERY_ALL_PACKAGES permission in the manifest lifts
     * that restriction for getInstalledApplications.
     *
     * Apps are filtered to those that have a launcher entry (getLaunchIntent ≠
     * null) so purely background services and libraries are excluded.
     * EEVDF itself is always excluded from the list.
     *
     * Package names are used as identifiers so reinstalling an app does not
     * require reconfiguring the bubble app list.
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

    private fun showAppPickerDialog() {
        val apps        = getInstalledUserApps()
        val currentSet  = AutoSwitchPrefs.getBubbleAppList(this)
        val checkedArr  = apps.map { it.packageName in currentSet }.toBooleanArray()
        val mutableCheck = checkedArr.copyOf()

        MaterialAlertDialogBuilder(this)
            .setTitle("Show bubble on these apps")
            .setMultiChoiceItems(
                apps.map { it.label }.toTypedArray(), mutableCheck
            ) { _, which, isChecked -> mutableCheck[which] = isChecked }
            .setPositiveButton("Save") { _, _ ->
                val selected = apps.filterIndexed { i, _ -> mutableCheck[i] }
                    .map { it.packageName }.toSet()
                AutoSwitchPrefs.setBubbleAppList(this, selected)
                refreshConfiguredAppsText()
            }
            .setNeutralButton("Clear all") { _, _ ->
                AutoSwitchPrefs.setBubbleAppList(this, emptySet())
                refreshConfiguredAppsText()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun refreshConfiguredAppsText() {
        val list = AutoSwitchPrefs.getBubbleAppList(this)
        tvConfiguredApps.text = if (list.isEmpty()) "All apps (no filter)"
        else list.joinToString(", ") { pkg ->
            // Try to resolve a friendly name; fall back to package name
            try { packageManager.getApplicationLabel(
                packageManager.getApplicationInfo(pkg, 0)).toString() }
            catch (_: PackageManager.NameNotFoundException) { pkg }
        }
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
            .setNegativeButton("Cancel") { _, _ -> switchCallDetection.isChecked = false }
            .show()
    }

    private fun showDeniedDialog(title: String, msg: String) {
        MaterialAlertDialogBuilder(this).setTitle(title).setMessage(msg)
            .setPositiveButton("OK", null).show()
    }

    private fun hasPhonePermission(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.READ_PHONE_STATE) ==
            PackageManager.PERMISSION_GRANTED
}
