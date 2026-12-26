package com.eevdf.capabilities.taskstorage

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import com.eevdf.kernel.network.Address
import com.eevdf.kernel.network.CoreRouter
import com.eevdf.kernel.network.EndpointHandler

/**
 * The saved mode of the phone-call task switch (v6.84.0) — the green / blue of the hover bubble.
 *
 * ONE row (id = 1): `enabled = true` is green (a call switches to the call task and a call end switches back), `false` is
 * blue (calls switch nothing). It stays as the user left it, across calls and restarts, until the bubble is tapped again.
 * No row means green, so a phone that never touched it behaves exactly as before.
 *
 * Device-local: the choice is about this phone's calls, so `SyncSchema` excludes the table, like [TaskWake].
 */
@Entity(tableName = "call_switch_mode")
data class CallSwitchMode(
    @PrimaryKey val id: Int = ROW_ID,
    val enabled: Boolean,
) {
    companion object { const val ROW_ID = 1 }
}

@Dao
interface CallSwitchModeDao {

    /** The saved mode, or null when nothing has been saved yet. */
    @Query("SELECT enabled FROM call_switch_mode WHERE id = 1")
    suspend fun get(): Boolean?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun put(row: CallSwitchMode)
}

/**
 * Serves the saved call-switch mode on the packet network, so call-autoswitch never touches the database: it calls
 * `task-storage/call-switch-mode.read` (read) and `task-storage/call-switch-mode.write` (write). Built when the process starts.
 *
 * A mode that cannot be read counts as GREEN — the behaviour before this existed — so a database problem can never leave call
 * switching silently off.
 */
class CallSwitchModeResponder(
    private val dao: CallSwitchModeDao,
    net: CoreRouter,
) {
    init {
        net.serve(MODE, "call-switch-mode.kt", EndpointHandler<Unit, Boolean> {
            try { dao.get() ?: true } catch (e: Exception) { true }
        })
        net.serve(MODE_SET, "call-switch-mode.kt", EndpointHandler<Boolean, Boolean> { enabled ->
            dao.put(CallSwitchMode(enabled = enabled))
            enabled
        })
    }

    private companion object {
        val MODE = Address("task-storage", "call-switch-mode.read")
        val MODE_SET = Address("task-storage", "call-switch-mode.write")
    }
}
