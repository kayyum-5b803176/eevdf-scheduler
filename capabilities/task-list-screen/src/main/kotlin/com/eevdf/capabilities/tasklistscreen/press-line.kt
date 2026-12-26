package com.eevdf.capabilities.tasklistscreen

import android.os.SystemClock
import android.util.Log
import androidx.lifecycle.viewModelScope
import com.eevdf.kernel.network.Address
import com.eevdf.kernel.network.Fields
import com.eevdf.kernel.network.Node
import com.eevdf.kernel.network.Reply
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Sends every Start / Stop press to `task-storage/press.create` (7.71.0). The time is taken at the press, not when it is saved, and presses are
 * saved in the order they were made. A slice that runs out, or a run another device stopped, is not a press and is never sent.
 */
internal class PressLine(private val vm: TaskViewModel) {

    private val port = vm.net.port(Node("task-list-screen", "press-line.kt"))
    private val inOrder = Mutex()   // first come, first served

    /** [limitMs]: how long the run lasts when nobody stops it. [door]: the second placement it is run through, if any. */
    fun start(taskId: String, limitMs: Long, door: String?) = send("START", taskId, limitMs, door)
    fun stop(taskId: String) = send("STOP", taskId, 0L)

    private fun send(action: String, taskId: String, limitMs: Long, door: String? = null) {
        val press = Fields.of(
            "action" to action, "taskId" to taskId, "limitMs" to limitMs, "door" to door.orEmpty(),
            "at" to vm.clock.nowEpochMillis(), "elapsed" to SystemClock.elapsedRealtime(),
        )
        vm.viewModelScope.launch {
            // Closing the screen must not lose a press that was already made.
            withContext(NonCancellable) {
                inOrder.withLock {
                    val reply = port.call<Fields, Unit>(PRESS, press)
                    if (reply !is Reply.Ok<*>) Log.w(TAG, "$action was not saved: $reply")
                }
            }
        }
    }

    private companion object {
        const val TAG = "PressLine"
        val PRESS = Address("task-storage", "press.create")
    }
}
