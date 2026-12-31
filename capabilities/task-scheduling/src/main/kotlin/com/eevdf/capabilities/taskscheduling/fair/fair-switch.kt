package com.eevdf.capabilities.taskscheduling

import android.util.Log
import com.eevdf.kernel.network.Address
import com.eevdf.kernel.network.CoreRouter
import com.eevdf.kernel.network.Port
import com.eevdf.kernel.network.Reply

/**
 * The switch of the `fair/` folder (7.97.0): what others may ask of it, as packets, and the only file of the folder that they may use. One
 * packet carries the whole job, never one number.
 */
object FairCalls {
    /** [VrtQuestion] → [VrtAnswer] */
    val VRT = Address("task-scheduling", "fair", "vrt.read")
    const val TIMEOUT_MS = 5_000L
}

/** One place in a list, with everything its VRT follows from. */
class VrtPlace(val id: String, val runs: List<RunEnd>, val moves: List<VrtMove>)

class VrtQuestion(val places: List<VrtPlace>) { override fun toString() = "${places.size} places" }

/** The VRT of each place that has one. */
class VrtAnswer(val vrt: Map<String, Double>) { override fun toString() = "${vrt.size} VRTs" }

/** The VRT of each of [places]. Null when the packet does not get through: the sender changes nothing then. */
suspend fun Port.askVrt(places: List<VrtPlace>): Map<String, Double>? {
    val reply = call<VrtQuestion, VrtAnswer>(FairCalls.VRT, VrtQuestion(places), FairCalls.TIMEOUT_MS)
    if (reply !is Reply.Ok<*>) Log.w("Scheduler", "${FairCalls.VRT} did not get through: $reply")
    return reply.orNull()?.vrt
}

/** Built once, when the app starts. */
fun startFair(net: CoreRouter) = FairEndpoints(net).serve()
