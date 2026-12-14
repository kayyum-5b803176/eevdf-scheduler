package com.eevdf.capabilities.bootreceiver

import android.content.Context
import android.content.Intent
import android.util.Log
import com.eevdf.capabilities.settingsstorage.contract.WakePrefs
import com.eevdf.kernel.clock.Clock
import com.eevdf.kernel.eventbus.EventBus
import com.eevdf.kernel.eventbus.RestoreReason
import com.eevdf.kernel.eventbus.RestoreRequest
import com.eevdf.kernel.eventbus.Topics
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout

/**
 * Turns a system trigger into one [Topics.SYSTEM_RESTORE_REQUESTED].
 *
 * The switch is Settings → platform → alarm → "Restore alarms after reboot" ([WakePrefs.isRearmOnBootEnabled], on by
 * default). It is the main switch for everything this capability does: off means nothing is published, for any reason —
 * no restore after a boot, an update or a background start, and so no "missed" notices at boot either. The features then
 * re-arm only when the app is opened.
 *
 * [bus] publish waits for every subscriber (each isolated, each limited to 5 s), so when [restore] returns the participants
 * are done — that is what lets the broadcast receiver finish only then. [mutex] keeps a boot broadcast and a process start
 * that arrive together from restoring at the same moment; participants are idempotent, so the second one is harmless.
 */
class BootRestorer(
    private val context: Context,
    private val bus: EventBus,
    private val clock: Clock,
) {
    private val mutex = Mutex()

    /**
     * Call once from `Application.onCreate`, after every handler has been built (so each has subscribed): the process
     * started — by the user, an alarm, or the call bubble service after a boot — so put back what the system forgot.
     */
    fun install() {
        CoroutineScope(Dispatchers.Default).launch { restore(RestoreReason.PROCESS_START) }
    }

    /** Publishes the restore request if the switch is on. Returns whether it was published. */
    suspend fun restore(reason: RestoreReason): Boolean {
        if (!WakePrefs.isRearmOnBootEnabled(context)) {
            Log.d(TAG, "restore $reason skipped: \"Restore alarms after reboot\" is off")
            return false
        }
        mutex.withLock {
            try {
                withTimeout(WAIT_LIMIT_MS) {
                    bus.publish(Topics.SYSTEM_RESTORE_REQUESTED, RestoreRequest(reason, clock.nowEpochMillis()), CAPABILITY_ID)
                }
            } catch (e: TimeoutCancellationException) {
                Log.w(TAG, "restore $reason: participants did not all finish in ${WAIT_LIMIT_MS} ms")
            } catch (e: Exception) {
                Log.e(TAG, "restore $reason failed", e)
            }
        }
        return true
    }

    companion object {
        private const val TAG = "BootRestorer"
        const val CAPABILITY_ID = "boot-receiver"

        /** Under the ~10 s a broadcast receiver may hold goAsync. */
        private const val WAIT_LIMIT_MS = 8_000L

        /** The restore reason for a broadcast action, or null for an action this capability does not handle. */
        fun reasonFor(action: String?): RestoreReason? = when (action) {
            Intent.ACTION_BOOT_COMPLETED,
            "android.intent.action.QUICKBOOT_POWERON",
            "com.htc.intent.action.QUICKBOOT_POWERON" -> RestoreReason.BOOT
            Intent.ACTION_MY_PACKAGE_REPLACED -> RestoreReason.APP_UPDATED
            else -> null
        }
    }
}
