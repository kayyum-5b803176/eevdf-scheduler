package com.eevdf.capabilities.taskstorage

import android.util.Log
import com.eevdf.kernel.network.CoreRouter
import com.eevdf.kernel.network.EndpointHandler
import com.eevdf.kernel.network.Fields
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.launch

/**
 * What the `account/` folder answers (7.97.0). It also looks by itself whenever a task or a hardlink changes: quotas, budgets, weights and
 * the tree can change from anywhere, so nobody has to tell.
 */
internal class AccountEndpoints(private val net: CoreRouter, private val figures: RunAccount, private val vrt: VrtAccount) {

    fun serve() {
        net.serve(AccountCalls.FIGURES, FILE, EndpointHandler<FiguresWork, Unit> { figures.write(it) })
        net.serve(AccountCalls.VRT, FILE, EndpointHandler<VrtWork, Unit> { vrt.settle(it.ran, it.everything) })
        net.serve(AccountCalls.MOVE, FILE, EndpointHandler<Fields, Boolean> { f ->
            vrt.move(f.string("place"), f.double("vrt"), MoveReason.valueOf(f.string("reason")), f.long("event"))
        })
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        scope.launch { figures.watch().conflate().collect { quietly { figures.settle() } } }
        scope.launch { vrt.watch().conflate().collect { quietly { vrt.settle(emptySet(), everything = false) } } }
    }

    private suspend fun quietly(work: suspend () -> Unit) {
        try { work() } catch (e: Exception) { Log.e("Account", "could not be worked out; the next change tries again", e) }
    }

    private companion object { const val FILE = "account-endpoints.kt" }
}
