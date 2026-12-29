package com.eevdf.capabilities.multidevicesync

import android.content.Intent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.lifecycleScope
import com.eevdf.capabilities.designsystem.entities.SkeletonIcon
import com.eevdf.capabilities.designsystem.output.OptionSheet
import com.eevdf.capabilities.designsystem.screens.ChoiceHandle
import com.eevdf.capabilities.designsystem.screens.MultiChoiceHandle
import com.eevdf.capabilities.designsystem.screens.ScreenActivity
import com.eevdf.capabilities.designsystem.screens.ScreenHandle
import com.eevdf.capabilities.designsystem.screens.StatusHandle
import com.eevdf.capabilities.designsystem.screens.ToggleHandle
import com.eevdf.capabilities.navigationroutes.FileManagerRoute
import com.eevdf.kernel.eventbus.SyncPhase
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import java.io.File
import javax.inject.Inject

/**
 * Multiuser sync (`assets/screens/multiuser-sync.screen.yaml`), two tabs.
 *
 * config: Sync (switch, with a sync-now icon while on), Sync Folder (with an icon to choose the SD card or ADB), When a timer ends, Details.
 * bluetooth: Sync with other devices, Other devices, Keep syncing when the app is closed, Bluetooth status. What the ways to other
 * devices are called and what they need of Android comes from whoever is plugged into `sync.connection`.
 *
 * The user chooses the shared folder (the same one in every user), switches sync on (if the folder already holds other users'
 * data and this user has tasks of their own, they are asked once what to do with them), and normally does nothing more.
 *
 * Everything shown comes from [SyncCoordinator.ui], collected as a flow. This screen holds no sync state of its own and never
 * touches the folder.
 */
@AndroidEntryPoint
class MultiUserSyncActivity : ScreenActivity() {

    @Inject lateinit var coordinator: SyncCoordinator

    override val screenName = "multiuser-sync"

    private lateinit var enableCard: ToggleHandle
    private lateinit var folderCard: StatusHandle
    private lateinit var ringCard: ChoiceHandle
    private lateinit var detailsCard: StatusHandle
    private lateinit var devicesCard: ToggleHandle
    private lateinit var peerCard: MultiChoiceHandle
    private lateinit var keepAliveCard: ToggleHandle
    private lateinit var btStatusCard: StatusHandle

    /** The open Details or status sheet, redrawn when the state changes; null when none is open. */
    private var detailsSheet: OptionSheet.ActionSheetHandle? = null
    private var btSheet: OptionSheet.ActionSheetHandle? = null

    private var pendingPhonePicker = false

    /** For example "Nearby devices" — needed once in every Android user that should take part. */
    private val devicePermission = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { answers ->
        val granted = answers.values.any { it }
        if (granted) coordinator.devicePermissionGranted()
        // A way that needs nothing more is enough to choose from.
        if (pendingPhonePicker && (granted || coordinator.ui.value.btPermission)) choosePhone()
        pendingPhonePicker = false
    }

    /** The in-app file manager, opened on the sync folder; it hands back the real path of the folder chosen. */
    private val folderPickerLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val path = result.takeIf { it.resultCode == RESULT_OK }?.data?.getStringExtra(FileManagerRoute.EXTRA_RESULT_PATH)
        if (path != null) {
            if (coordinator.setFolderPath(File(path))) {
                // A folder on the card was chosen, so the card it is.
                if (coordinator.hasOwnFolder()) changePlace(own = false) else coordinator.refreshMembers()
            } else {
                MaterialAlertDialogBuilder(this)
                    .setTitle("Folder not usable")
                    .setMessage("That folder is not on the phone's storage or an SD card, so it cannot be shared. Choose another one.")
                    .setPositiveButton("OK", null)
                    .show()
            }
        }
    }

    override fun onScreen(screen: ScreenHandle) {
        enableCard = screen.toggle("sync-enable")
        folderCard = screen.status("folder")
        ringCard = screen.choice("ring-mode")
        detailsCard = screen.status("details")
        devicesCard = screen.toggle("bluetooth")
        peerCard = screen.multichoice("peer")
        keepAliveCard = screen.toggle("keep-alive")
        btStatusCard = screen.status("bt-status")

        enableCard.onChange { checked -> onEnableChanged(checked) }
        folderCard.onClick { pickFolder() }
        folderCard.onIcon(SkeletonIcon.SD_CARD) {
            OptionSheet.show(this, listOf(PLACE_CARD, PLACE_ADB), if (coordinator.hasOwnFolder()) PLACE_ADB else PLACE_CARD, { choosePlace(it) })
        }
        ringCard.bind({ if (coordinator.ui.value.ringHandover) RING_HANDOVER else RING_SWARM }) { picked ->
            coordinator.setRingMode(handover = picked == RING_HANDOVER)
        }
        ringCard.disabled = {
            // Ringing is shared through the sync, so there is nothing to choose while it is off.
            if (coordinator.ui.value.enabled) emptyMap()
            else mapOf(RING_SWARM to "switch sync on first", RING_HANDOVER to "switch sync on first")
        }
        enableCard.onAction(SkeletonIcon.SYNC) {
            coordinator.syncNow()
            coordinator.refreshMembers()
        }
        enableCard.onIcon(SkeletonIcon.TUNE) {
            OptionSheet.showMany(this, coordinator.allParts, coordinator.chosenParts()) { chosen -> coordinator.chooseParts(chosen) }
        }
        detailsCard.onClick {
            detailsSheet = OptionSheet.showActions(this, { detailLines(coordinator.ui.value) }, { emptyList() }, onDismiss = { detailsSheet = null })
        }

        devicesCard.onChange { checked -> onDevicesChanged(checked) }
        peerCard.onOpen { onChoosePhone() }
        keepAliveCard.onChange { checked -> onKeepAliveChanged(checked) }
        btStatusCard.onClick {
            btSheet = OptionSheet.showActions(this, { deviceLines(coordinator.ui.value) }, { emptyList() }, onDismiss = { btSheet = null })
        }

        lifecycleScope.launch {
            coordinator.ui.collect { state -> bind(state) }
        }
        coordinator.refreshMembers()
    }

    // ── Enable ────────────────────────────────────────────────────────────────

    private fun onEnableChanged(checked: Boolean) {
        if (!checked) {
            coordinator.setEnabled(false)
            return
        }
        if (!coordinator.hasFolder()) {
            // Nothing to sync with yet. Leave the switch off and send the user to the one thing that is missing.
            enableCard.checked = false
            MaterialAlertDialogBuilder(this)
                .setTitle("Choose a folder first")
                .setMessage("Pick the shared folder on the SD card, or choose ADB with the card icon, then switch sync on.")
                .setPositiveButton("Choose folder") { _, _ -> pickFolder() }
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
            enableCard.checked = false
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

    // ── Other devices ─────────────────────────────────────────────────────────────

    private fun onDevicesChanged(checked: Boolean) {
        val state = coordinator.ui.value
        if (checked && !state.btAvailable) {
            devicesCard.checked = false
            sayNone(state)
            return
        }
        if (checked && !state.enabled) {
            devicesCard.checked = false
            say("Switch Sync on first", "Phone-to-phone sync works through Sync. Switch it on on the config tab, then come back.")
            return
        }
        if (checked && !state.btPermission) {
            devicesCard.checked = false
            pendingPhonePicker = state.btPeers.isEmpty()
            devicePermission.launch(state.btMissing.toTypedArray())
            coordinator.setDevices(true)
            return
        }
        coordinator.setDevices(checked)
        if (checked && state.btPeers.isEmpty()) choosePhone()
    }

    private fun onKeepAliveChanged(checked: Boolean) {
        val state = coordinator.ui.value
        if (!state.btEnabled || !state.btPermission) {
            keepAliveCard.checked = state.btKeepAlive
            say("Switch phone sync on first", "Turn on Sync with other devices, and allow Nearby devices, before keeping it running in the background.")
            return
        }
        coordinator.setKeepAlive(checked)
    }

    private fun onChoosePhone() {
        val state = coordinator.ui.value
        if (!state.btAvailable) {
            sayNone(state)
            return
        }
        if (state.btMissing.isNotEmpty()) {
            pendingPhonePicker = true
            devicePermission.launch(state.btMissing.toTypedArray())
        } else {
            choosePhone()
        }
    }

    private fun sayNone(state: SyncCoordinator.UiState) = say("No ${state.btNames}", "This phone has no ${state.btNames}.")

    /** Lists the devices already paired in Android's settings; nothing is scanned. */
    private fun choosePhone() {
        lifecycleScope.launch { showPhones(coordinator.pairedPhones()) }
    }

    private fun showPhones(phones: List<Pair<String, String>>) {
        if (phones.isEmpty()) {
            val state = coordinator.ui.value
            val dialog = MaterialAlertDialogBuilder(this)
                .setTitle("No paired devices")
                .setMessage("Pair the devices in Android's ${state.btNames} settings first, then come back here.")
                .setNegativeButton("Cancel", null)
            if (state.btSettings.isNotEmpty()) dialog.setPositiveButton("Open ${state.btNames} settings") { _, _ -> startActivity(Intent(state.btSettings)) }
            dialog.show()
            return
        }
        // Two devices can have the same name: then the end of the address tells them apart.
        val twice = phones.groupingBy { it.first }.eachCount().filterValues { it > 1 }.keys
        val labels = phones.associate { (name, address) -> (if (name in twice) "$name (${address.takeLast(5)})" else name) to (address to name) }
        val chosen = coordinator.ui.value.btPeers.keys
        peerCard.choose(labels.keys.toList(), labels.filterValues { it.first in chosen }.keys) { now ->
            // A chosen device that is not paired any more stays chosen; it is only not listed here.
            val unlisted = coordinator.ui.value.btPeers.filterKeys { address -> labels.values.none { it.first == address } }
            coordinator.setDevices(true, unlisted + now.mapNotNull { labels[it] })
        }
    }

    private fun say(title: String, message: String) {
        MaterialAlertDialogBuilder(this).setTitle(title).setMessage(message).setPositiveButton("OK", null).show()
    }

    // ── Binding ───────────────────────────────────────────────────────────────

    private fun bind(state: SyncCoordinator.UiState) {
        if (enableCard.checked != state.enabled) enableCard.checked = state.enabled
        enableCard.detail = when (state.phase) {
            SyncPhase.DISABLED -> null
            SyncPhase.IDLE -> "waiting for changes"
            SyncPhase.SYNCING -> "syncing…"
            SyncPhase.OK -> if (state.waiting) "waiting for another device" else "up to date"
            SyncPhase.ERROR -> "problem"
        }
        folderCard.state = state.folderLabel ?: "No folder selected"
        ringCard.selected = if (state.ringHandover) RING_HANDOVER else RING_SWARM
        detailsCard.state = "${state.members.size} members · ${state.pendingChanges} waiting"

        if (devicesCard.checked != state.btEnabled) devicesCard.checked = state.btEnabled
        devicesCard.detail = if (state.btEnabled) shortState(state) else null
        peerCard.summary = state.btPeers.values.joinToString().ifEmpty { "No device chosen" }
        if (keepAliveCard.checked != state.btKeepAlive) keepAliveCard.checked = state.btKeepAlive
        btStatusCard.state = when {
            state.btLastExchangeMs > 0L -> "last exchange ${formatAgo(state.btLastExchangeMs)}"
            else -> shortState(state)
        }

        detailsSheet?.refresh()
        btSheet?.refresh()
    }

    /** One short phrase for the state of the links; the full text is in the status sheet. */
    private fun shortState(s: SyncCoordinator.UiState): String = when {
        !s.btAvailable -> "no ${s.btNames}"
        !s.enabled -> "sync is off"
        !s.btPermission -> "needs permission"
        s.btPeers.isEmpty() -> "no device chosen"
        s.btStatus.length <= 28 -> s.btStatus.ifBlank { "waiting" }
        else -> "see status"
    }

    // ── Sheets ────────────────────────────────────────────────────────────────

    private fun detailLines(s: SyncCoordinator.UiState): List<Pair<String, String>> {
        val lines = ArrayList<Pair<String, String>>()
        lines.add("This user" to s.memberName)
        lines.add("Joined the shared data" to if (s.joined) "yes" else "not yet")
        if (s.phase == SyncPhase.ERROR) lines.add("Problem" to (s.message ?: "Sync problem"))
        if (s.lastSyncMs > 0L) lines.add("Last sync" to formatAgo(s.lastSyncMs))
        if (s.pendingChanges > 0L) lines.add("Waiting to be written" to "${s.pendingChanges} change(s)")
        lines.add("Written to the ${if (s.ownFolder) "app folder" else "card"} this session" to formatBytes(s.sessionWrittenBytes))
        if (s.lastWrittenBytes > 0L) lines.add("Last write" to formatBytes(s.lastWrittenBytes))
        if (s.folderBytes > 0L) lines.add("Sync data ${if (s.ownFolder) "in the app" else "on the card"}" to formatBytes(s.folderBytes))
        lines.add("When a timer ends" to if (s.ringHandover) "rings on ${s.ringOwnerName ?: "the phone used last"}" else "every phone rings")
        if (s.ownFolder && s.users.isEmpty()) lines.add("Other users (ADB)" to "none has answered yet")
        for ((user, at) in s.users) lines.add("User $user (ADB)" to if (at > 0L) "last exchange ${formatAgo(at)}" else "no exchange since the app started")
        if (s.members.isNotEmpty()) {
            lines.add("Members (${s.members.size})" to "")
            for (m in s.members) {
                val who = if (m.isMe) "${m.name} (this user)" else m.name
                lines.add(who to "last change ${formatAgo(m.lastWriteMs)}")
            }
        }
        return lines
    }

    private fun deviceLines(s: SyncCoordinator.UiState): List<Pair<String, String>> {
        val lines = ArrayList<Pair<String, String>>()
        lines.add("Status" to if (!s.enabled) "Switch Sync on first." else s.btStatus)
        if (s.btLastExchangeMs > 0L) lines.add("Last exchange" to "${formatAgo(s.btLastExchangeMs)} — ${s.btLastSummary ?: ""}")
        s.btClockWarning?.let { lines.add("Warning" to it) }
        if (s.btKeepAlive) lines.add("Background sync" to "on; a permanent notification shows while it runs")
        return lines.filter { it.second.isNotBlank() }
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

    /**
     * Opens the file manager on the sync folder (its own remembered location, never the one export or import use).
     * The manager asks for "All files access" itself when it is missing, which the sync folder needs: it is read and
     * appended to by its real path.
     */
    private fun pickFolder() {
        folderPickerLauncher.launch(
            FileManagerRoute.intent(
                this, FileManagerRoute.ACTION_SYNC, FileManagerRoute.MODE_PICK_FOLDER,
                title = "Sync folder",
                startPath = coordinator.folderPath(),
            )
        )
    }

    // ── SD card or ADB ────────────────────────────────────────────────────────

    private fun choosePlace(picked: String) {
        val own = picked == PLACE_ADB
        if (own == coordinator.hasOwnFolder()) return
        if (!own) { if (coordinator.folderUri() == null) pickFolder() else changePlace(own = false); return }
        lifecycleScope.launch {
            if (coordinator.usersAllowed()) { changePlace(own = true); return@launch }
            val user = android.os.Process.myUid() / 100_000
            say("ADB permission is missing", "Run this once on a computer, for each user:\n\nadb shell pm grant --user $user $packageName android.permission.INTERACT_ACROSS_USERS")
        }
    }

    private fun changePlace(own: Boolean) {
        lifecycleScope.launch {
            folderCard.enabled = false
            val problem = coordinator.useOwnFolder(own)
            folderCard.enabled = true
            coordinator.refreshMembers()
            when {
                problem == null -> Unit
                own -> MaterialAlertDialogBuilder(this@MultiUserSyncActivity)
                    .setTitle("SD card not copied")
                    .setMessage("$problem\n\nNothing was changed. If the card is gone for good, you can go on without it: this user keeps all its tasks and sends them to the others again.")
                    .setPositiveButton("Go on without it") { _, _ -> lifecycleScope.launch { coordinator.useOwnFolder(true, fresh = true)?.let { say("Not changed", it) } } }
                    .setNegativeButton("Cancel", null)
                    .show()
                else -> say("Not changed", problem)
            }
        }
    }

    private companion object {
        const val PLACE_CARD = "SD card"
        const val PLACE_ADB = "ADB, no SD card"
        const val RING_SWARM = "Swarm"
        const val RING_HANDOVER = "Handover"
    }
}
