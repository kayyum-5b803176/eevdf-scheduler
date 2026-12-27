package com.eevdf.capabilities.multidevicesync

import com.eevdf.kernel.clock.Clock
import com.eevdf.kernel.eventbus.EventBus
import com.eevdf.kernel.network.CoreRouter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.sync.Mutex

/**
 * The switch of the `alarm/` folder (7.79.6): the ONLY file of this folder that the coordinator may use (7.80.1). `alarm-ringer` asks here
 * whether a timer may ring (`alarm/ring.check`) and `task-wake` whether a wake may (`alarm/wake.check`); both are critical. The
 * coordinator's messages are answered by [AlarmEndpoints]; quick looks for the settings screen stay plain functions. What the folder may
 * send is `switchCalls["alarm"]` in the manifest. A trace that stops here names this file.
 */
internal class AlarmSwitch(
    bus: EventBus,
    net: CoreRouter,
    clock: Clock,
    scope: CoroutineScope,
    /** The coordinator's one lock: shared-table writes never overlap a sync or a Bluetooth round. */
    lock: Mutex,
    syncEnabled: () -> Boolean,
    database: () -> SyncDb,
    phoneId: suspend () -> String?,
    phoneName: () -> String,
    linkedTo: (String) -> Boolean,
    appOnScreen: () -> Boolean,
    sendSoon: () -> Unit,
    report: suspend (String) -> Unit,
) {
    private val alarms = AlarmSync(bus, net, clock, scope, lock, syncEnabled, database, phoneId, phoneName, linkedTo, appOnScreen, sendSoon, report)

    init {
        alarms.start()
        AlarmEndpoints(net, alarms).serve()
    }

    /** Reads the shared state into memory, once the engine has made its tables: when sync starts. */
    suspend fun look() = alarms.refresh()

    val isHandover: Boolean get() = alarms.mode == RingMode.HANDOVER

    /** In Handover: the phone that currently rings. */
    val ownerName: String? get() = alarms.ownerName

    companion object {
        /** The folder's name, which is also the switch's name in addresses and in the manifest. */
        const val FOLDER = "alarm"

        /** Makes the tables this folder shares, when they are not there yet. */
        fun prepare(db: SyncDb) = SharedState(db).ensure()
    }
}
