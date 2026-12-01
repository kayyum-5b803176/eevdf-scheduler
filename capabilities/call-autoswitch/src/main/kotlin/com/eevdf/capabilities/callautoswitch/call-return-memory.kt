package com.eevdf.capabilities.callautoswitch

import android.content.Context

/**
 * [CallReturnStore] on the phone: call-autoswitch's OWN preferences (the `call_switch_state` file — the same one the old call
 * service used, so a backup that carries it still carries this). Saved, not just held in memory, so a call that outlives the
 * process can still put things back. It stores only ids and a flag; it never touches tasks or the database.
 */
internal class PrefsCallReturnStore(private val context: Context) : CallReturnStore {

    private val prefs get() = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    override fun begin(taskId: String?, symlinkId: String?, membershipId: String?, wasRunning: Boolean) {
        // commit(), not apply(): small, and it must be on disk before the call can outlive the process.
        prefs.edit()
            .putBoolean(KEY_ACTIVE, true)
            .putString(KEY_TASK, taskId)
            .putString(KEY_SYMLINK, symlinkId)
            .putString(KEY_MEMBERSHIP, membershipId)
            .putBoolean(KEY_RUNNING, wasRunning)
            .commit()
    }

    override fun load(): CallReturn {
        val p = prefs
        return CallReturn(
            active       = p.getBoolean(KEY_ACTIVE, false),
            taskId       = p.getString(KEY_TASK, null),
            symlinkId    = p.getString(KEY_SYMLINK, null),
            membershipId = p.getString(KEY_MEMBERSHIP, null),
            wasRunning   = p.getBoolean(KEY_RUNNING, false),
        )
    }

    override fun clear() {
        prefs.edit()
            .remove(KEY_ACTIVE).remove(KEY_TASK).remove(KEY_SYMLINK).remove(KEY_MEMBERSHIP).remove(KEY_RUNNING)
            .remove(KEY_LEGACY)
            .commit()
    }

    private companion object {
        const val PREFS          = "call_switch_state"
        const val KEY_ACTIVE     = "cs_call_active"
        const val KEY_TASK       = "cs_saved_task_id"
        const val KEY_SYMLINK    = "cs_saved_symlink_id"
        const val KEY_MEMBERSHIP = "cs_saved_membership_id"
        const val KEY_RUNNING    = "cs_was_running"
        const val KEY_LEGACY     = "cs_call_task_id_active"   // written by the removed call service
    }
}
