package com.eevdf.capabilities.multidevicesync

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import android.view.MenuItem
import android.view.View
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.Toolbar
import androidx.lifecycle.lifecycleScope
import com.eevdf.capabilities.multidevicesync.R
import com.eevdf.capabilities.multidevicesync.logic.SyncCoordinator
import com.eevdf.kernel.eventbus.SyncPhase
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.switchmaterial.SwitchMaterial
import com.google.android.material.tabs.TabLayout
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Settings screen for multi-user sync.
 *
 * The user:
 *  1. Chooses the shared folder on the SD card (the same one in every user).
 *  2. Switches sync on. If the folder already holds other users' data and
 *     this user has tasks of their own, they are asked once what to do with
 *     them — keep them too (the default) or use the shared data only.
 *  3. Can force a sync with "Sync Now"; normally there is no need.
 *
 * Two tabs: "Sync" (everything above) and "Tool" (the multiuser ping, see [PingToolTab]).
 *
 * Everything shown comes from [SyncCoordinator.ui], collected as a flow.
 * This screen holds no sync state of its own and never touches the folder.
 */
@AndroidEntryPoint
class MultiUserSyncActivity : AppCompatActivity() {

    @Inject lateinit var coordinator: SyncCoordinator

    private lateinit var switchEnable: SwitchMaterial
    private lateinit var tvFolderPath: TextView
    private lateinit var tvSyncStatus: TextView
    private lateinit var tvDetails: TextView
    private lateinit var btnPickFolder: MaterialButton
    private lateinit var btnSyncNow: MaterialButton
    private lateinit var layoutFolderRow: View
    private lateinit var switchBluetooth: SwitchMaterial
    private lateinit var tvBluetoothPeer: TextView
    private lateinit var tvBluetoothStatus: TextView
    private lateinit var btnChoosePhone: MaterialButton
    private lateinit var switchKeepAlive: SwitchMaterial
    private lateinit var groupRingMode: android.widget.RadioGroup
    private lateinit var tvRingMode: TextView
    private var bindingBluetooth = false

    private lateinit var scrollSync: View
    private lateinit var scrollTool: View
    private lateinit var pingTab: PingToolTab
    /** 0 = Sync, 1 = Tool. */
    private var selectedTab = 0

    /** "Nearby devices" — needed once in every Android user that should take part. */
    private val bluetoothPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            coordinator.bluetoothPermissionGranted()
            if (pendingPhonePicker) choosePhone()
        }
        pendingPhonePicker = false
    }
    private var pendingPhonePicker = false

    /** True while the switch is being set from code, so its listener ignores the change. */
    private var bindingSwitch = false

    private val folderPickerLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val uri = result.data?.data
        if (result.resultCode == RESULT_OK && uri != null) {
            persistFolderPermission(uri)
            coordinator.setFolder(uri)
            coordinator.refreshMembers()
        }
    }

    /** Returning from the system "All files access" page. */
    private val manageStorageLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        if (Environment.isExternalStorageManager()) launchFolderPicker()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_multiuser_sync)

        val toolbar = findViewById<Toolbar>(R.id.multiUserSyncToolbar)
        setSupportActionBar(toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        supportActionBar?.title = "Multiuser Sync"

        switchEnable = findViewById(R.id.switchSyncEnable)
        tvFolderPath = findViewById(R.id.tvSyncFolderPath)
        tvSyncStatus = findViewById(R.id.tvSyncStatus)
        tvDetails = findViewById(R.id.tvSyncDetails)
        btnPickFolder = findViewById(R.id.btnPickSyncFolder)
        btnSyncNow = findViewById(R.id.btnSyncNow)
        layoutFolderRow = findViewById(R.id.layoutSyncFolderRow)
        switchBluetooth = findViewById(R.id.switchBluetooth)
        tvBluetoothPeer = findViewById(R.id.tvBluetoothPeer)
        tvBluetoothStatus = findViewById(R.id.tvBluetoothStatus)
        btnChoosePhone = findViewById(R.id.btnChoosePhone)
        switchKeepAlive = findViewById(R.id.switchKeepAlive)
        groupRingMode = findViewById(R.id.groupRingMode)
        tvRingMode = findViewById(R.id.tvRingMode)

        scrollSync = findViewById(R.id.scrollSync)
        scrollTool = findViewById(R.id.scrollTool)
        pingTab = PingToolTab(this, coordinator)
        val tabs = findViewById<TabLayout>(R.id.tabLayout)
        tabs.addTab(tabs.newTab().setText("Sync"))
        tabs.addTab(tabs.newTab().setText("Tool"))
        tabs.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(tab: TabLayout.Tab) = showTab(tab.position)
            override fun onTabUnselected(tab: TabLayout.Tab) {}
            override fun onTabReselected(tab: TabLayout.Tab) {}
        })
        val firstTab = savedInstanceState?.getInt(KEY_TAB) ?: 0
        tabs.getTabAt(firstTab)?.select()
        showTab(firstTab)

        switchKeepAlive.setOnCheckedChangeListener { _, checked ->
            if (!bindingBluetooth) coordinator.setKeepAlive(checked)
        }
        groupRingMode.setOnCheckedChangeListener { _, id ->
            if (!bindingBluetooth) coordinator.setRingMode(handover = id == R.id.radioHandover)
        }

        switchBluetooth.setOnCheckedChangeListener { _, checked ->
            if (bindingBluetooth) return@setOnCheckedChangeListener
            if (checked && !coordinator.ui.value.btPermission) {
                setBluetoothSwitch(false)
                pendingPhonePicker = coordinator.ui.value.btPeerName == null
                bluetoothPermission.launch(android.Manifest.permission.BLUETOOTH_CONNECT)
                coordinator.setBluetooth(true)
                return@setOnCheckedChangeListener
            }
            coordinator.setBluetooth(checked)
            if (checked && coordinator.ui.value.btPeerName == null) choosePhone()
        }
        btnChoosePhone.setOnClickListener {
            if (!coordinator.ui.value.btPermission) {
                pendingPhonePicker = true
                bluetoothPermission.launch(android.Manifest.permission.BLUETOOTH_CONNECT)
            } else {
                choosePhone()
            }
        }

        switchEnable.setOnCheckedChangeListener { _, checked ->
            if (!bindingSwitch) onSwitchChanged(checked)
        }
        btnPickFolder.setOnClickListener { requestStorageAccessThenPickFolder() }
        btnSyncNow.setOnClickListener {
            coordinator.syncNow()
            coordinator.refreshMembers()
        }

        lifecycleScope.launch {
            coordinator.ui.collect { state -> bind(state) }
        }
        coordinator.refreshMembers()
    }

    // ── Tabs ──────────────────────────────────────────────────────────────────

    private fun showTab(position: Int) {
        selectedTab = position
        scrollSync.visibility = if (position == 0) View.VISIBLE else View.GONE
        scrollTool.visibility = if (position == 1) View.VISIBLE else View.GONE
        applyFastPoll()
    }

    /** The Tool tab wants a faster look at the folder, but only while it is on screen. */
    private fun applyFastPoll() {
        val onScreen = selectedTab == 1 && lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)
        coordinator.setFastPoll(onScreen)
        coordinator.ping.setScreenWatch(onScreen)
    }

    override fun onResume() {
        super.onResume()
        applyFastPoll()
        pingTab.onResume()
    }

    override fun onPause() {
        coordinator.setFastPoll(false)
        coordinator.ping.setScreenWatch(false)
        super.onPause()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(KEY_TAB, selectedTab)
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (item.itemId == android.R.id.home) { finish(); return true }
        return super.onOptionsItemSelected(item)
    }

    // ── Switch ────────────────────────────────────────────────────────────────

    private fun onSwitchChanged(checked: Boolean) {
        if (!checked) {
            coordinator.setEnabled(false)
            return
        }
        if (coordinator.folderUri() == null) {
            // Nothing to sync with yet. Leave the switch off and send the
            // user to the one thing that is missing.
            setSwitch(false)
            MaterialAlertDialogBuilder(this)
                .setTitle("Choose a folder first")
                .setMessage("Pick the shared folder on the SD card, then switch sync on.")
                .setPositiveButton("Choose folder") { _, _ -> requestStorageAccessThenPickFolder() }
                .setNegativeButton("Cancel", null)
                .show()
            return
        }
        lifecycleScope.launch {
            if (!coordinator.wouldJoinExistingGroup()) {
                coordinator.setEnabled(true)
                return@launch
            }
            // Hold the switch off until the user has answered.
            setSwitch(false)
            MaterialAlertDialogBuilder(this@MultiUserSyncActivity)
                .setTitle("Join the shared data")
                .setMessage(
                    "This folder already has data from other users, and this user has tasks too.\n\n" +
                        "KEEP MINE TOO — anything only this user has is added for everyone. Where both " +
                        "have the same task, the shared version is used. Nothing is lost.\n\n" +
                        "SHARED ONLY — this user ends up with exactly the shared data. Choose this if " +
                        "this user's copy is old and may still contain tasks the others deleted.\n\n" +
                        "Either way a safety copy of this user's data is kept first."
                )
                .setPositiveButton("Keep mine too") { _, _ ->
                    coordinator.setEnabled(true, SyncCoordinator.JoinMode.KEEP_MINE)
                }
                .setNeutralButton("Shared only") { _, _ ->
                    coordinator.setEnabled(true, SyncCoordinator.JoinMode.GROUP_ONLY)
                }
                .setNegativeButton("Cancel", null)
                .show()
        }
    }

    private fun setSwitch(checked: Boolean) {
        bindingSwitch = true
        switchEnable.isChecked = checked
        bindingSwitch = false
    }

    // ── Binding ───────────────────────────────────────────────────────────────

    private fun bind(state: SyncCoordinator.UiState) {
        pingTab.bindSync(state.enabled)
        if (switchEnable.isChecked != state.enabled) setSwitch(state.enabled)
        tvFolderPath.text = state.folderLabel ?: "No folder selected"
        layoutFolderRow.visibility = View.VISIBLE
        btnSyncNow.visibility = if (state.enabled) View.VISIBLE else View.GONE

        tvSyncStatus.text = when (state.phase) {
            SyncPhase.DISABLED -> "Sync is off"
            SyncPhase.IDLE -> "Waiting for changes"
            SyncPhase.SYNCING -> "Syncing…"
            SyncPhase.OK -> "✓  Up to date"
            SyncPhase.ERROR -> "⚠  ${state.message ?: "Sync problem"}"
        }
        tvSyncStatus.setTextColor(
            resources.getColor(
                when (state.phase) {
                    SyncPhase.ERROR -> android.R.color.holo_red_dark
                    SyncPhase.SYNCING -> android.R.color.holo_orange_dark
                    SyncPhase.OK -> R.color.syncDotOK
                    else -> R.color.textSecondary
                },
                theme
            )
        )
        tvDetails.text = details(state)

        if (switchBluetooth.isChecked != state.btEnabled) setBluetoothSwitch(state.btEnabled)
        switchBluetooth.isEnabled = state.btAvailable && state.enabled
        btnChoosePhone.isEnabled = state.btAvailable
        tvBluetoothPeer.text = state.btPeerName?.let { "Other phone: $it" } ?: "No phone chosen"
        val lines = ArrayList<String>()
        if (!state.enabled) lines.add("Switch Multiuser Sync on first.") else lines.add(state.btStatus)
        if (state.btLastExchangeMs > 0L) lines.add("Last exchange: ${formatAgo(state.btLastExchangeMs)} — ${state.btLastSummary ?: ""}")
        state.btClockWarning?.let { lines.add("⚠  $it") }
        if (state.btKeepAlive) lines.add("Background sync is on: a permanent notification shows while it runs.")

        bindingBluetooth = true
        switchKeepAlive.isChecked = state.btKeepAlive
        switchKeepAlive.isEnabled = state.btEnabled && state.btPermission
        groupRingMode.check(if (state.ringHandover) R.id.radioHandover else R.id.radioSwarm)
        bindingBluetooth = false
        groupRingMode.isEnabled = state.enabled
        tvRingMode.text = if (state.ringHandover) {
            "Ringing now goes to: ${state.ringOwnerName ?: "the phone used last"}. The other phones stay silent " +
                "and stop with it. A phone that cannot reach the ringing phone rings anyway."
        } else {
            "Every synced phone rings. Stop it on any one and the others stop within a second or two " +
                "(with Bluetooth), or when their app next syncs."
        }
        tvBluetoothStatus.text = lines.filter { it.isNotBlank() }.joinToString("\n")
    }

    private fun setBluetoothSwitch(checked: Boolean) {
        bindingBluetooth = true
        switchBluetooth.isChecked = checked
        bindingBluetooth = false
    }

    /** Lists the phones already paired in Android's Bluetooth settings; nothing is scanned. */
    private fun choosePhone() {
        val phones = coordinator.pairedPhones()
        if (phones.isEmpty()) {
            MaterialAlertDialogBuilder(this)
                .setTitle("No paired phones")
                .setMessage("Pair the two phones in Android's Bluetooth settings first, then come back here.")
                .setPositiveButton("Open Bluetooth settings") { _, _ ->
                    startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
                }
                .setNegativeButton("Cancel", null)
                .show()
            return
        }
        MaterialAlertDialogBuilder(this)
            .setTitle("Sync with which phone?")
            .setItems(phones.map { it.first }.toTypedArray()) { _, which ->
                val (name, address) = phones[which]
                coordinator.setBluetooth(true, address, name)
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun details(s: SyncCoordinator.UiState): String {
        val lines = ArrayList<String>()
        lines.add("This user: ${s.memberName}")
        lines.add(if (s.joined) "Joined the shared data" else "Not joined yet")
        if (s.lastSyncMs > 0L) lines.add("Last sync: ${formatAgo(s.lastSyncMs)}")
        if (s.pendingChanges > 0L) lines.add("Waiting to be written: ${s.pendingChanges} change(s)")
        lines.add("Written to the card this session: ${formatBytes(s.sessionWrittenBytes)}")
        if (s.lastWrittenBytes > 0L) lines.add("Last write: ${formatBytes(s.lastWrittenBytes)}")
        if (s.folderBytes > 0L) lines.add("Sync data on the card: ${formatBytes(s.folderBytes)}")
        if (s.members.isNotEmpty()) {
            lines.add("")
            lines.add("Members (${s.members.size}):")
            for (m in s.members) {
                val who = if (m.isMe) "${m.name} (this user)" else m.name
                lines.add("  • $who — last change ${formatAgo(m.lastWriteMs)}")
            }
        }
        return lines.joinToString("\n")
    }

    private fun formatBytes(bytes: Long): String = when {
        bytes < 1024L -> "$bytes B"
        bytes < 1024L * 1024L -> "%.1f KB".format(bytes / 1024.0)
        else -> "%.2f MB".format(bytes / (1024.0 * 1024.0))
    }

    private fun formatAgo(epochMs: Long): String {
        val diffMs = System.currentTimeMillis() - epochMs
        return when {
            diffMs < 5_000L -> "just now"
            diffMs < 60_000L -> "${diffMs / 1000}s ago"
            diffMs < 3_600_000L -> "${diffMs / 60_000}m ago"
            diffMs < 86_400_000L -> "${diffMs / 3_600_000}h ago"
            else -> "${diffMs / 86_400_000}d ago"
        }
    }

    // ── Folder ────────────────────────────────────────────────────────────────

    private fun persistFolderPermission(uri: Uri) {
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        try {
            contentResolver.takePersistableUriPermission(uri, flags)
        } catch (_: SecurityException) {
            // Not every provider offers a persistable grant. The folder is
            // reached by its real path anyway, so this is not fatal.
        }
    }

    /**
     * The sync folder is read and appended to by its real path, which on
     * Android 11+ needs "All files access". Without it a folder on an SD
     * card cannot be reached at all, so this is asked for before the picker
     * rather than offered as optional.
     */
    private fun requestStorageAccessThenPickFolder() {
        if (Environment.isExternalStorageManager()) {
            launchFolderPicker()
            return
        }
        MaterialAlertDialogBuilder(this)
            .setTitle("Storage access")
            .setMessage(
                "To use a folder on the SD card, allow 'All files access' for this app on the next screen."
            )
            .setPositiveButton("Continue") { _, _ ->
                manageStorageLauncher.launch(
                    Intent(
                        Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                        Uri.parse("package:$packageName")
                    )
                )
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun launchFolderPicker() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
            addFlags(
                Intent.FLAG_GRANT_READ_URI_PERMISSION or
                    Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                    Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
            )
        }
        folderPickerLauncher.launch(intent)
    }

    private companion object {
        const val KEY_TAB = "multiuser_tab"
    }
}
