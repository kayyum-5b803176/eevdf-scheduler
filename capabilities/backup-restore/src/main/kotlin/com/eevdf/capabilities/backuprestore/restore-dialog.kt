package com.eevdf.capabilities.backuprestore

import android.content.Context
import android.widget.CheckBox
import android.widget.LinearLayout
import androidx.appcompat.app.AlertDialog
import com.eevdf.capabilities.designsystem.R
import com.eevdf.kernel.network.Plug

/** Asks how to restore, and what to do afterwards (what others plugged in, `backup.after-restore`); "replace" needs a second, explicit confirmation. */
internal fun askRestoreMode(context: Context, plugs: List<Plug>, onChosen: (replace: Boolean, then: List<Plug>) -> Unit) {
    val boxes = plugs.map { plug -> plug to CheckBox(context).apply { text = plug.label } }
    fun ticked() = boxes.filter { it.second.isChecked }.map { it.first }
    val side = context.resources.getDimensionPixelSize(R.dimen.app_spacing_xl)
    val rows = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; setPadding(side, 0, side, 0); boxes.forEach { addView(it.second) } }
    AlertDialog.Builder(context)
        .setTitle("Restore Backup")
        .setMessage(
            "ADD MISSING — brings back anything in the backup that is not here now. " +
                "Nothing you currently have is changed or removed.\n\n" +
                "REPLACE — makes your tasks and history exactly equal to the backup, and restores " +
                "its settings. Anything newer than the backup is removed. If sync is on, this " +
                "reaches every other user too.\n\n" +
                "A safety copy of the current data is kept first either way."
        )
        .setView(rows)
        .setPositiveButton("Add missing") { _, _ -> onChosen(false, ticked()) }
        .setNeutralButton("Replace") { _, _ ->
            AlertDialog.Builder(context)
                .setTitle("Replace everything?")
                .setMessage("Tasks and history that are not in the backup will be removed, for every synced user.")
                .setPositiveButton("Replace") { _, _ -> onChosen(true, ticked()) }
                .setNegativeButton("Cancel", null)
                .show()
        }
        .setNegativeButton("Cancel", null)
        .show()
}
