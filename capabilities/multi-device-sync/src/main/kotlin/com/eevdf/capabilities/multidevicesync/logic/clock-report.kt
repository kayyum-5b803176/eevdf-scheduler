package com.eevdf.capabilities.multidevicesync.logic

import android.content.Context
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import com.eevdf.kernel.network.Address
import com.eevdf.kernel.network.CoreRouter
import com.eevdf.kernel.network.Fields
import com.eevdf.kernel.network.Node
import com.eevdf.kernel.network.Reply

/**
 * Tells task-storage which device this profile lives on, and how the clocks of two devices compared when they met (7.74.0). It decides
 * nothing: task-storage works out the shared time.
 */
internal class ClockReport(private val appContext: Context, net: CoreRouter) {

    private val port = net.port(Node("multi-device-sync", LogicSwitch.FOLDER, "clock-report.kt"))
    @Volatile private var toldDevice: String? = null
    private val toldClocks = java.util.Collections.synchronizedSet(HashSet<DeviceExchange.Clocks>())

    fun steady() = DeviceExchange.Steady(
        Settings.Global.getInt(appContext.contentResolver, Settings.Global.BOOT_COUNT, 0).toLong(), SystemClock.elapsedRealtime(),
    )

    /** Once per app start is enough: the device of a profile does not change. */
    suspend fun livesOn(folder: SyncFolder?) {
        val device = try { folder?.deviceId() } catch (_: java.io.IOException) { null } ?: return
        if (device != toldDevice && send(Fields.of("device" to device))) toldDevice = device
    }

    /** Every round of one connection carries the same measurement; it is sent once. */
    suspend fun met(folder: SyncFolder?, result: DeviceExchange.Result) {
        val c = result.clocks ?: return
        val device = try { folder?.deviceId() } catch (_: java.io.IOException) { null } ?: return
        if (c in toldClocks) return
        val sent = send(Fields.of(
            "device" to device, "aElapsed" to c.myElapsed, "aAt" to c.myAt, "b" to result.remoteDevice,
            "bBoot" to c.theirBoot, "bElapsed" to c.theirElapsed, "bAt" to c.theirAt, "errorMs" to c.errorMs,
        ))
        if (sent) toldClocks += c
    }

    private suspend fun send(fields: Fields): Boolean {
        val reply = port.call<Fields, Unit>(MATCH, fields)
        if (reply !is Reply.Ok<*>) Log.w("ClockReport", "clocks were not saved: $reply")
        return reply is Reply.Ok<*>
    }

    private companion object { val MATCH = Address("task-storage", "clock-match.write") }
}
