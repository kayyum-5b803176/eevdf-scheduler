package com.eevdf.capabilities.multidevicesync

import android.content.Context
import com.eevdf.kernel.network.CoreRouter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.sync.Mutex

/**
 * The switch of the `settings/` folder (7.79.6): the ONLY file of this folder that the coordinator may use (7.80.1). It hears
 * `settings.changed` from `settings-storage` and `settings.apply` from the coordinator, and asks `settings-storage` for values and to use
 * them: `switchCalls["settings"]` in the manifest. A trace that stops here names this file.
 */
internal class SettingsSwitch(
    context: Context,
    net: CoreRouter,
    options: SyncOptions,
    scope: CoroutineScope,
    /** The coordinator's one lock: the shared table is never written during a sync or a restore. */
    lock: Mutex,
    database: () -> SyncDb,
    me: () -> String,
    enabled: () -> Boolean,
    now: () -> Long,
    /** Something was shared: send it. */
    sendSoon: () -> Unit,
) {
    init { SettingsSync(context, net, options, scope, lock, database, place = me, enabled = enabled, now = now, sendSoon = sendSoon) }

    companion object {
        /** The folder's name, which is also the switch's name in addresses and in the manifest. */
        const val FOLDER = "settings"
    }
}
