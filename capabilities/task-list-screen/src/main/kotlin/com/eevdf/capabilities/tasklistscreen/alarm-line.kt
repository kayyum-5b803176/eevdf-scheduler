package com.eevdf.capabilities.tasklistscreen

import android.util.Log
import com.eevdf.kernel.eventbus.AlarmDelayStartRequest
import com.eevdf.kernel.eventbus.AlarmTimerExpireRequest
import com.eevdf.kernel.eventbus.AlarmTimerStartRequest
import com.eevdf.kernel.network.Address
import com.eevdf.kernel.network.CoreRouter
import com.eevdf.kernel.network.Node
import com.eevdf.kernel.network.Reply
import com.eevdf.kernel.network.toFields

/**
 * The timer owner's line to `alarm-ringer` on the packet network (7.36.0): one named node per file (so the Traffic tab says which file
 * sent a command), from the named file, straight through this capability's router. Each command waits for the reply, as the bus did, and a command that
 * did not get through is logged with where the packet stopped or was lost, so a timer that never armed its alarm leaves a trace.
 */
internal class AlarmLine(net: CoreRouter, file: String) {

    private val port = net.port(Node("task-list-screen", file))

    suspend fun start(request: AlarmTimerStartRequest) = send(START, request.toFields())
    suspend fun pause() = send(PAUSE, Unit)
    suspend fun cancelScheduled() = send(CANCEL, Unit)
    suspend fun delayStart(request: AlarmDelayStartRequest) = send(DELAY_START, request.toFields())
    suspend fun expire(request: AlarmTimerExpireRequest) = send(EXPIRE, request.toFields())
    suspend fun stop() = send(STOP, Unit)

    private suspend fun <Req> send(to: Address, request: Req): Reply<Unit> {
        val reply = port.call<Req, Unit>(to, request)
        if (reply !is Reply.Ok) {
            val lost = reply.trace.lostAt?.let { ", lost at $it" }.orEmpty()
            Log.w(TAG, "$to did not answer: $reply$lost")
        }
        return reply
    }

    private companion object {
        const val TAG = "AlarmLine"
        val START = Address("alarm-ringer", "schedule-start")
        val PAUSE = Address("alarm-ringer", "schedule-pause")
        val CANCEL = Address("alarm-ringer", "schedule-cancel")
        val DELAY_START = Address("alarm-ringer", "schedule-delay-start")
        val EXPIRE = Address("alarm-ringer", "ring-expire")
        val STOP = Address("alarm-ringer", "ring-stop")
    }
}
