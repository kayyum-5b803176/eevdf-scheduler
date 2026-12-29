package com.eevdf.capabilities.backuprestore

import android.content.Context
import com.eevdf.kernel.network.Address
import com.eevdf.kernel.network.CoreRouter
import com.eevdf.kernel.network.Fields
import com.eevdf.kernel.network.Node
import com.eevdf.kernel.network.Reply
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** What a backup or a safety copy yields: a private database file, and settings if the backup had any. */
internal class Unpacked(val database: File, val settingsJson: String?)

/**
 * The one restore that runs (7.80.3). It belongs to the app and not to the page, so turning the phone or leaving the page never cuts it in
 * half: the data and then the settings are brought in, and the page that is open, or the next one, shows how it ended.
 */
internal object RestoreRun {

    sealed class State(val card: String) {
        class Reading(card: String) : State(card)
        class Restoring(card: String) : State(card)
        class ShuttingDown(card: String) : State(card)
        class Ended(card: String, val ok: Boolean, val message: String) : State(card)
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _state = MutableStateFlow<State?>(null)
    val state: StateFlow<State?> = _state.asStateFlow()

    /** Brings in what [prepare] yields. [replace]: make everything equal to the backup; otherwise only add what is missing.
     *  [shutDown]: when that worked, the app is shut down at once, before the new data can ring. */
    @Synchronized fun start(context: Context, net: CoreRouter, card: String, replace: Boolean, shutDown: Boolean, prepare: () -> Unpacked) {
        val running = _state.value
        if (running != null && running !is State.Ended) return
        _state.value = State.Reading(card)
        val app = context.applicationContext
        scope.launch {
            _state.value = try {
                val unpacked = prepare()
                _state.value = State.Restoring(card)
                val ended = bringIn(app, net, card, replace, unpacked)
                if (shutDown && ended.ok) goDown(net, ended) else ended
            } catch (e: Exception) {
                State.Ended(card, false, "Nothing was changed: ${e.message}")
            }
        }
    }

    /** The page has shown how it ended. */
    fun shown(ended: State.Ended) { _state.compareAndSet(ended, null) }

    /** The app ends a moment after a good answer, so the page only says that it is going down. */
    private suspend fun goDown(net: CoreRouter, ended: State.Ended): State {
        val reply = net.port(Node("backup-restore", "restore-run.kt")).call<Fields, Fields>(APP_STOP, Fields.EMPTY)
        val problem = if (reply is Reply.Ok) reply.value.stringOr("error", "") else "The app could not be shut down ($reply)"
        return if (problem.isEmpty()) State.ShuttingDown(ended.card) else State.Ended(ended.card, true, "${ended.message}\n$problem")
    }

    private suspend fun bringIn(app: Context, net: CoreRouter, card: String, replace: Boolean, unpacked: Unpacked): State.Ended {
        val reply = net.port(Node("backup-restore", "restore-run.kt"))
            .call<Fields, Fields>(BACKUP_APPLY, Fields.of("path" to unpacked.database.absolutePath, "replace" to replace), RESTORE_MS)
        val result = when (reply) {
            is Reply.Ok -> reply.value
            // Not known to be over: say so, and leave the file it may still be reading.
            is Reply.TimedOut -> return State.Ended(card, false, "The restore did not answer in time. Look at your tasks before trying again.")
            else -> {
                unpacked.database.delete()
                return State.Ended(card, false, "Nothing was changed: the restore could not start ($reply)")
            }
        }
        val ok = result.boolean("ok")
        var message = result.string("message")
        if (ok && unpacked.settingsJson != null) {
            message += try {
                // Replace makes the settings equal to the backup; Add missing only adds those never set here.
                SettingsBackup.importJson(app, unpacked.settingsJson, replace)
                "\nSettings restored — close and reopen the app to see all of them."
            } catch (e: Exception) {
                "\nSettings could not be restored: ${e.message}"
            }
        }
        return State.Ended(card, ok, message)
    }

    private val APP_STOP = Address("shutdown", "app.stop")
    private val BACKUP_APPLY = Address("multi-device-sync", "backup.apply")
    private const val RESTORE_MS = 60L * 60L * 1000L
}
