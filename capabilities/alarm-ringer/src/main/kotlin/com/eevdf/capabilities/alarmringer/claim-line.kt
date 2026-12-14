package com.eevdf.capabilities.alarmringer

import android.util.Log
import com.eevdf.kernel.eventbus.ForegroundClaimResult
import com.eevdf.kernel.eventbus.ForegroundServiceRequest
import com.eevdf.kernel.network.Address
import com.eevdf.kernel.network.CoreRouter
import com.eevdf.kernel.network.Node
import com.eevdf.kernel.network.Reply

/**
 * One file's way to `foreground-service`'s claims (7.38.0): a node, named by the file that sends, in this capability's top folder. The timer, expired and
 * restore claims are made and released through it, so each shows in the event log as `net:foreground-service/claim-...` with the
 * file's name as the sender. A claim that does not get through is logged here and by the network; the AlarmManager path still fires.
 */
internal class ClaimLine(net: CoreRouter, file: String) {
    private val port = net.port(Node("alarm-ringer", file))

    suspend fun start(request: ForegroundServiceRequest): Reply<ForegroundClaimResult> {
        val reply = port.call<ForegroundServiceRequest, ForegroundClaimResult>(START, request)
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
