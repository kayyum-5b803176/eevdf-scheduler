package com.eevdf.capabilities.taskstorage

import android.os.Handler
import android.os.Looper
import com.eevdf.kernel.network.Address
import com.eevdf.kernel.network.CoreRouter
import com.eevdf.kernel.network.EndpointHandler
import com.eevdf.kernel.network.Fields
import com.eevdf.kernel.network.Multicasts

/** Looks again who is hidden: when a voice said its answer changes by the clock, and when a feature says its setting changed. */
internal class LookAgain(net: CoreRouter, private val now: () -> Long, private val look: () -> Unit) {
    private val handler = Handler(Looper.getMainLooper())
    private val run = Runnable { look() }

    init {
        val here = Address("task-storage", "hidden.changed")
        net.serve(here, "look-again.kt", EndpointHandler<Fields, Unit> { _ -> handler.post(run) })
        net.subscribe(Multicasts.HIDDEN_CHANGED, here)
    }

    fun at(ms: Long) {
        handler.removeCallbacks(run)
        if (ms != Long.MAX_VALUE) handler.postDelayed(run, (ms - now()).coerceAtLeast(0L))
    }
}
