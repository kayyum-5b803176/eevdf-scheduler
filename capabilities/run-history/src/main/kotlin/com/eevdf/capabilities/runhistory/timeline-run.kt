package com.eevdf.capabilities.runhistory

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * One finished run calculated from the presses (7.73.0). Never written by a timer: task-storage works these rows out again whenever a
 * press arrives, and every device gets the same ones. So the table is not synced, and losing it loses nothing.
 */
@Entity(tableName = "timeline_run", indices = [Index("taskId"), Index("startEpoch")])
data class TimelineRun(
    /** The id of the START press. */
    @PrimaryKey val id: String,
    val taskId: String,
    val startEpoch: Long,
    val endEpoch: Long,
    val durationSecs: Long,
    val prevTaskId: String?,
    val weekDay: Int,
    /** The groups that were above the task when the run was first seen, separated by spaces: moving the task later does not move its past. */
    val groups: String,
    val loadSnapshotCognitive: Double,
    val loadSnapshotPhysical: Double,
    val loadSnapshotEmotional: Double,
) {
    val groupIds: List<String> get() = if (groups.isEmpty()) emptyList() else groups.split(' ')
}

/** Every run the app shows: the history from before 7.73.0 and the calculated runs after it. */
internal const val HISTORY = "(SELECT id, taskId, startEpoch, durationSecs, prevTaskId, weekDay, loadSnapshotCognitive, " +
    "loadSnapshotPhysical, loadSnapshotEmotional FROM run_log UNION ALL SELECT -rowid AS id, taskId, startEpoch, durationSecs, " +
    "prevTaskId, weekDay, loadSnapshotCognitive, loadSnapshotPhysical, loadSnapshotEmotional FROM timeline_run)"
