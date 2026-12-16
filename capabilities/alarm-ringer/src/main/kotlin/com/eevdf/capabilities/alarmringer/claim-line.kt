package com.eevdf.capabilities.alarmringer

import android.util.Log
import com.eevdf.kernel.eventbus.ForegroundClaimResult
import com.eevdf.kernel.eventbus.ForegroundServiceRequest
import com.eevdf.kernel.network.Address
import com.eevdf.kernel.network.CoreRouter
import com.eevdf.kernel.network.Node
import com.eevdf.kernel.network.Port
import com.eevdf.kernel.network.Reply
import com.eevdf.kernel.network.Fields
import com.eevdf.kernel.network.toFields

/**
 * One file's way to `foreground-service`'s claims (7.38.0): a node, named by the file that sends (and its folder, when it is in a sub-folder). The timer, expired and
 * restore claims are made and released through it, so each shows in the bus log as `net:foreground-service/claim-...` with the
 * file's name as the sender. A claim that does not get through is logged here and by the network; the AlarmManager path still fires.
 */
internal class ClaimLine private constructor(private val port: Port) {
    /** For a file in the top folder: its packets leave straight by this capability's router. */
    constructor(net: CoreRouter, file: String) : this(net.port(Node("alarm-ringer", file)))

    /** For a file in the sub-folder [folder]: its packets leave by that folder's switch file first. */
    constructor(net: CoreRouter, folder: String, file: String) : this(net.port(Node("alarm-ringer", folder, file)))

    suspend fun start(request: ForegroundServiceRequest): Reply<ForegroundClaimResult> {
        val reply = port.call<Fields, ForegroundClaimResult>(START, request.toFields())
        if (reply !is Reply.Ok<*>) Log.w(TAG, "claim ${request.ownerId} did not get through: $reply")
        return reply
    }

    suspend fun stop(ownerId: String): Reply<Unit> {
        val reply = port.call<String, Unit>(STOP, ownerId)
        if (reply !is Reply.Ok<*>) Log.w(TAG, "release $ownerId did not get through: $reply")
        return reply
    }

    private companion object {
        const val TAG = "ClaimLine"
        val START = Address("foreground-service", "claim-start")
        val STOP = Address("foreground-service", "claim-stop")
    }
}
