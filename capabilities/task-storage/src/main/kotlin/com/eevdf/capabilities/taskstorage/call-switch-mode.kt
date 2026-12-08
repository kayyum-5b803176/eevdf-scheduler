package com.eevdf.capabilities.taskstorage

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import com.eevdf.kernel.eventbus.EventBus
import com.eevdf.kernel.eventbus.Topics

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
 * Answers `call-switch.mode-requested` and `call-switch.mode-set-requested`, so call-autoswitch never touches the database: it
 * asks over the bus. Built when the process starts (like the other responders).
 *
 * A mode that cannot be read counts as GREEN — the behaviour before this existed — so a database problem can never leave call
 * switching silently off.
 */
class CallSwitchModeResponder(
    private val dao: CallSwitchModeDao,
    bus: EventBus,
) {
    init {
        bus.respondTo(Topics.CALL_SWITCH_MODE_REQUESTED, CAPABILITY_ID) { _ ->
            try { dao.get() ?: true } catch (e: Exception) { true }
        }
        bus.respondTo(Topics.CALL_SWITCH_MODE_SET_REQUESTED, CAPABILITY_ID) { enabled ->
            dao.put(CallSwitchMode(enabled = enabled))
            enabled
        }
    }

    private companion object {
        const val CAPABILITY_ID = "task-storage"
    }
}
