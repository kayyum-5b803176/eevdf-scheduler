package com.eevdf.capabilities.taskstorage

import android.util.Log
import com.eevdf.capabilities.runhistory.TimelineRun
import com.eevdf.capabilities.taskscheduling.DeadlinePlug
import com.eevdf.capabilities.taskscheduling.LoadPlug
import com.eevdf.capabilities.taskscheduling.QuotaPlug
import com.eevdf.kernel.clock.Clock
import com.eevdf.kernel.network.Address
import com.eevdf.kernel.network.CoreRouter
import com.eevdf.kernel.network.Fields
import com.eevdf.kernel.network.Node
import com.eevdf.kernel.network.Port
import com.eevdf.kernel.network.Reply

/**
 * The switch of the `account/` folder (7.97.0): what the other files of `task-storage` send to it, as packets, and the only file of the
 * folder that they may use.
 */
internal object AccountCalls {
    val FIGURES = Address("task-storage", "account", "figures.write")   // [FiguresWork] → {}
    val VRT = Address("task-storage", "account", "vrt.write")           // [VrtWork] → {}
    val MOVE = Address("task-storage", "account", "vrt-move.create")    // {place, vrt, reason, event} → was it moved?
    val ORDER = Address("task-storage", "order.write")                  // {}: what the account sends itself
    const val TIMEOUT_MS = 30_000L
}

/** What a look at the presses found. [everything]: work out all tasks, not only those of the [changed] runs. */
internal class FiguresWork(val totals: Map<String, TimelineBook.Totals>, val changed: List<TimelineRun>, val everything: Boolean) {
    override fun toString() = "${totals.size} totals, ${changed.size} runs" + if (everything) ", everything" else ""
}

/** [ran]: the tasks and groups whose runs changed. */
internal class VrtWork(val ran: Set<String>, val everything: Boolean) {
    override fun toString() = "${ran.size} ran" + if (everything) ", everything" else ""
}

/** Why a VRT moved. A new feature that moves one adds its reason here. */
enum class MoveReason {
    /** The place is new, or was there before moves were saved. */
    BEGIN,
    /** Woke up from sleep. */
    WAKE,
    /** Got a waiting slot. */
    SLOT,
    /** A hardlink became the task's home. */
    HOME,
    /** It came into a list: its home is another group now (7.98.14), or it is not done any more (7.98.31). */
    MOVE,
    /** Another weight; the VRT stays. */
    WEIGHT;

    val word = name.lowercase()

    /** [event] tells two events of one place apart; it must not depend on the device. 0: there is only one, as for a new place. */
    fun id(place: String, event: Long) = if (event == 0L) "$word:$place" else "$word:$place:$event"
}

/** Builds this folder's part. Called once, when the app starts. */
internal fun startAccount(db: TaskDatabase, net: CoreRouter, clock: Clock) {
    val figures = net.port(Node("task-storage", "account", "run-account.kt"))
    val vrt = net.port(Node("task-storage", "account", "vrt-account.kt"))
    AccountEndpoints(net, RunAccount(db, figures.connect(QuotaPlug.COUNT), figures.connect(DeadlinePlug.COUNT), figures.connect(LoadPlug.READ)), VrtAccount(db, vrt, clock)).serve()
}

/**
 * Total time, run count, used quota, used deadline budget and load follow. Sent inside the save that changed the runs, so all is saved or
 * nothing: when it does not get through the save is undone, and the next press tries again.
 */
internal suspend fun Port.writeFigures(work: FiguresWork) {
    val reply = call<FiguresWork, Unit>(AccountCalls.FIGURES, work, AccountCalls.TIMEOUT_MS)
    check(reply is Reply.Ok<*>) { "${AccountCalls.FIGURES}: $reply" }
}

/** The VRTs follow. When it does not get through, the next change of a task or a run brings them. */
internal suspend fun Port.writeVrt(ran: Set<String>, everything: Boolean) {
    val reply = call<VrtWork, Unit>(AccountCalls.VRT, VrtWork(ran, everything), AccountCalls.TIMEOUT_MS)
    if (reply !is Reply.Ok<*>) Log.w("Account", "${AccountCalls.VRT} did not get through: $reply")
}

/** Puts a task or hardlink at [vrt], see [VrtAccount.move]. When it does not get through the place keeps the VRT it had. */
internal suspend fun Port.moveVrt(place: String, vrt: Double, reason: MoveReason, event: Long = 0L) {
    val reply = call<Fields, Boolean>(AccountCalls.MOVE, Fields.of("place" to place, "vrt" to vrt, "reason" to reason.name, "event" to event), AccountCalls.TIMEOUT_MS)
    if (reply.orNull() != true) Log.w("Account", "${AccountCalls.MOVE} (${reason.word}) changed nothing: $reply")
}

/** The account's own packet: VRTs changed, so lag and virtual deadlines follow. */
internal suspend fun Port.tellOrderChanged() {
    val reply = call<Fields, Unit>(AccountCalls.ORDER, Fields.EMPTY, AccountCalls.TIMEOUT_MS)
    if (reply !is Reply.Ok<*>) Log.w("Account", "${AccountCalls.ORDER} did not get through: $reply")
}
