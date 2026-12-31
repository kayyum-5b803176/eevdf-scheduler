package com.eevdf.capabilities.taskstorage
import com.eevdf.capabilities.runhistory.RunLogDao

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import java.io.File
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.eevdf.capabilities.runhistory.RunDailySummary
import com.eevdf.capabilities.runhistory.RunLogEntry
import com.eevdf.capabilities.runhistory.RunMonthlySummary
import com.eevdf.capabilities.runhistory.TimelineRun
import com.eevdf.capabilities.settingsstorage.Setting
import com.eevdf.capabilities.settingsstorage.SettingDao
import com.eevdf.capabilities.taskstorage.Task

@Database(
    entities = [
        Task::class,
        RunLogEntry::class,
        RunDailySummary::class,
        RunMonthlySummary::class,
        InterruptReturnEntry::class,
        TaskLoadFactor::class,
        TaskLink::class,                // ← new: symlinks
        TaskMembership::class,          // ← new: hardlink extra placements
        MembershipAcl::class,           // ← new: per-placement child visibility (hardlink ACL)
        TaskWake::class,                // ← new: scheduled wake per task (task-wake)
        WakeReturn::class,              // ← new: the wake preempt return stack
        TaskFork::class,                // ← new: "forked from" links (the process tree's PPID)
        CallSwitchMode::class,          // ← new: the hover bubble's saved green / blue mode (device-local)
        Press::class,                   // ← new: every Start / Stop press, what the timeline is calculated from
        TimelineRun::class,             // ← new: the runs calculated from the presses (not synced)
        ClockMatch::class,              // ← new: how two devices' clocks compared when they met
        PlaceDevice::class,             // ← new: which device a place lives on
        TotalBase::class,               // ← new: each task's total at the shared beginning
        Setting::class,                 // ← new: the settings, one row each (owned by settings-storage)
        VrtMoveRow::class,              // ← new: the moves of a VRT that are not runs (owned by account/)
    ],
    version  = 41,                      // ← bumped from 40 (vrt_move)
    exportSchema = true
)
abstract class TaskDatabase : RoomDatabase() {

    abstract fun taskDao(): TaskDao
    abstract fun runLogDao(): RunLogDao
    abstract fun interruptReturnDao(): InterruptReturnDao
    abstract fun taskLoadFactorDao(): TaskLoadFactorDao
    abstract fun taskLinkDao(): TaskLinkDao             // ← new
    abstract fun taskMembershipDao(): TaskMembershipDao // ← new
    abstract fun membershipAclDao(): MembershipAclDao   // ← new: hardlink ACL
    abstract fun taskWakeDao(): TaskWakeDao             // ← new: scheduled wakes
    abstract fun taskForkDao(): TaskForkDao             // ← new: forks
    abstract fun callSwitchModeDao(): CallSwitchModeDao // ← new: bubble mode
    abstract fun pressDao(): PressDao                   // ← new: Start / Stop presses
    abstract fun accountDao(): AccountDao               // ← new: the counted numbers of a task
    abstract fun settingDao(): SettingDao               // ← new: settings
    abstract fun vrtDao(): VrtDao                       // ← new: the VRT and its moves

    companion object {
        @Volatile
        private var INSTANCE: TaskDatabase? = null

        /** version 1 → 2: add cgroup hierarchy columns */
        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE tasks ADD COLUMN parentId TEXT")
                db.execSQL("ALTER TABLE tasks ADD COLUMN isGroup INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE tasks ADD COLUMN isGroupExpanded INTEGER NOT NULL DEFAULT 1")
            }
        }

        private const val DB_NAME = "eevdf_task_database"

        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE tasks ADD COLUMN isInterrupt INTEGER NOT NULL DEFAULT 0")
            }
        }

        /** version 3 → 4: add wall-clock deadline for accurate timer across kills / sleep */
        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE tasks ADD COLUMN timerDeadlineEpoch INTEGER NOT NULL DEFAULT 0")
                db.execSQL("UPDATE tasks SET isRunning = 0 WHERE timerDeadlineEpoch = 0")
            }
        }

        /** version 4 → 5: add task type + notification delay */
        private val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE tasks ADD COLUMN taskType TEXT NOT NULL DEFAULT 'DEFAULT'")
                db.execSQL("ALTER TABLE tasks ADD COLUMN notificationDelaySeconds INTEGER NOT NULL DEFAULT 0")
            }
        }

        /** version 5 → 6: Notice type rest duration + repeat count */
        private val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE tasks ADD COLUMN notificationRestSeconds INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE tasks ADD COLUMN notificationRepeatCount INTEGER NOT NULL DEFAULT 0")
            }
        }

        /** version 6 → 7: pinned CPU share per task (null = auto-float) */
        private val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE tasks ADD COLUMN pinnedShare INTEGER")
            }
        }

        /** version 7 → 8: auto-calculated internal weight derived from pinnedShare (null = use priority) */
        private val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE tasks ADD COLUMN internalWeight REAL")
            }
        }

        private val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE tasks ADD COLUMN accumulatedMs  INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE tasks ADD COLUMN startTimeEpoch INTEGER NOT NULL DEFAULT 0")
                db.execSQL("UPDATE tasks SET accumulatedMs = (timeSliceSeconds - remainingSeconds) * 1000")
                db.execSQL("""
                    UPDATE tasks
                       SET startTimeEpoch = timerDeadlineEpoch - remainingSeconds * 1000
                     WHERE isRunning = 1
                       AND timerDeadlineEpoch > (strftime('%s','now') * 1000)
                """.trimIndent())
                db.execSQL("""
                    UPDATE tasks
                       SET isRunning        = 0,
                           remainingSeconds = 0,
                           accumulatedMs    = timeSliceSeconds * 1000
                     WHERE isRunning = 1
                       AND startTimeEpoch = 0
                """.trimIndent())
            }
        }

        private val MIGRATION_9_10 = object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE tasks ADD COLUMN quotaSeconds         INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE tasks ADD COLUMN quotaPeriodSeconds   INTEGER NOT NULL DEFAULT 86400")
                db.execSQL("ALTER TABLE tasks ADD COLUMN quotaPeriodStartEpoch INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE tasks ADD COLUMN quotaUsedSeconds     INTEGER NOT NULL DEFAULT 0")
            }
        }

        private val MIGRATION_10_11 = object : Migration(10, 11) {
            override fun migrate(db: SupportSQLiteDatabase) {
                val existing = mutableSetOf<String>()
                val cursor = db.query("PRAGMA table_info(tasks)")
                cursor.use {
                    val nameIdx = it.getColumnIndex("name")
                    while (it.moveToNext()) existing.add(it.getString(nameIdx))
                }
                if ("quotaSeconds" !in existing)
                    db.execSQL("ALTER TABLE tasks ADD COLUMN quotaSeconds          INTEGER NOT NULL DEFAULT 0")
                if ("quotaPeriodSeconds" !in existing)
                    db.execSQL("ALTER TABLE tasks ADD COLUMN quotaPeriodSeconds    INTEGER NOT NULL DEFAULT 86400")
                if ("quotaPeriodStartEpoch" !in existing)
                    db.execSQL("ALTER TABLE tasks ADD COLUMN quotaPeriodStartEpoch INTEGER NOT NULL DEFAULT 0")
                if ("quotaUsedSeconds" !in existing)
                    db.execSQL("ALTER TABLE tasks ADD COLUMN quotaUsedSeconds      INTEGER NOT NULL DEFAULT 0")
            }
        }

        private val MIGRATION_11_12 = object : Migration(11, 12) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS run_log (
                        id          INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        taskId      TEXT    NOT NULL,
                        startEpoch  INTEGER NOT NULL,
                        durationSecs INTEGER NOT NULL,
                        prevTaskId  TEXT,
                        weekDay     INTEGER NOT NULL DEFAULT 0
                    )
                """.trimIndent())
                db.execSQL("CREATE INDEX IF NOT EXISTS idx_run_log_taskId     ON run_log(taskId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS idx_run_log_startEpoch ON run_log(startEpoch)")
                db.execSQL("CREATE INDEX IF NOT EXISTS idx_run_log_prevTaskId ON run_log(prevTaskId)")
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS run_daily (
                        taskId       TEXT    NOT NULL,
                        dayEpoch     INTEGER NOT NULL,
                        totalSecs    INTEGER NOT NULL,
                        runCount     INTEGER NOT NULL,
                        switchInCount INTEGER NOT NULL DEFAULT 0,
                        weekDay      INTEGER NOT NULL DEFAULT 0,
                        PRIMARY KEY(taskId, dayEpoch)
                    )
                """.trimIndent())
                db.execSQL("CREATE INDEX IF NOT EXISTS idx_run_daily_dayEpoch ON run_daily(dayEpoch)")
                db.execSQL("CREATE INDEX IF NOT EXISTS idx_run_daily_taskId   ON run_daily(taskId)")
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS run_monthly (
                        taskId      TEXT    NOT NULL,
                        monthEpoch  INTEGER NOT NULL,
                        totalSecs   INTEGER NOT NULL,
                        runCount    INTEGER NOT NULL,
                        PRIMARY KEY(taskId, monthEpoch)
                    )
                """.trimIndent())
                db.execSQL("CREATE INDEX IF NOT EXISTS idx_run_monthly_monthEpoch ON run_monthly(monthEpoch)")
                db.execSQL("CREATE INDEX IF NOT EXISTS idx_run_monthly_taskId     ON run_monthly(taskId)")
            }
        }

        private val MIGRATION_12_13 = object : Migration(12, 13) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("DROP TABLE IF EXISTS run_log")
                db.execSQL("DROP TABLE IF EXISTS run_daily")
                db.execSQL("DROP TABLE IF EXISTS run_monthly")
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS `run_log` (
                        `id`           INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `taskId`       TEXT    NOT NULL,
                        `startEpoch`   INTEGER NOT NULL,
                        `durationSecs` INTEGER NOT NULL,
                        `prevTaskId`   TEXT,
                        `weekDay`      INTEGER NOT NULL
                    )
                """.trimIndent())
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_run_log_taskId`     ON `run_log`(`taskId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_run_log_startEpoch` ON `run_log`(`startEpoch`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_run_log_prevTaskId` ON `run_log`(`prevTaskId`)")
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS `run_daily` (
                        `taskId`        TEXT    NOT NULL,
                        `dayEpoch`      INTEGER NOT NULL,
                        `totalSecs`     INTEGER NOT NULL,
                        `runCount`      INTEGER NOT NULL,
                        `switchInCount` INTEGER NOT NULL,
                        `weekDay`       INTEGER NOT NULL,
                        PRIMARY KEY(`taskId`, `dayEpoch`)
                    )
                """.trimIndent())
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_run_daily_dayEpoch` ON `run_daily`(`dayEpoch`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_run_daily_taskId`   ON `run_daily`(`taskId`)")
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS `run_monthly` (
                        `taskId`     TEXT    NOT NULL,
                        `monthEpoch` INTEGER NOT NULL,
                        `totalSecs`  INTEGER NOT NULL,
                        `runCount`   INTEGER NOT NULL,
                        PRIMARY KEY(`taskId`, `monthEpoch`)
                    )
                """.trimIndent())
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_run_monthly_monthEpoch` ON `run_monthly`(`monthEpoch`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_run_monthly_taskId`     ON `run_monthly`(`taskId`)")
            }
        }

        private val MIGRATION_13_14 = object : Migration(13, 14) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE tasks ADD COLUMN interruptSlot TEXT NOT NULL DEFAULT 'A'")
            }
        }

        private val MIGRATION_14_15 = object : Migration(14, 15) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS tasks_new (
                        id TEXT NOT NULL PRIMARY KEY,
                        name TEXT NOT NULL,
                        description TEXT NOT NULL DEFAULT '',
                        timeSliceSeconds INTEGER NOT NULL DEFAULT 1500,
                        remainingSeconds INTEGER NOT NULL DEFAULT 1500,
                        vruntime REAL NOT NULL DEFAULT 0.0,
                        totalRunTime INTEGER NOT NULL DEFAULT 0,
                        priority INTEGER NOT NULL DEFAULT 4,
                        isCompleted INTEGER NOT NULL DEFAULT 0,
                        isRunning INTEGER NOT NULL DEFAULT 0,
                        accumulatedMs INTEGER NOT NULL DEFAULT 0,
                        startTimeEpoch INTEGER NOT NULL DEFAULT 0,
                        runCount INTEGER NOT NULL DEFAULT 0,
                        virtualDeadline REAL NOT NULL DEFAULT 0.0,
                        isGroup INTEGER NOT NULL DEFAULT 0,
                        parentId TEXT,
                        isGroupExpanded INTEGER NOT NULL DEFAULT 1,
                        taskType TEXT NOT NULL DEFAULT 'DEFAULT',
                        color INTEGER NOT NULL DEFAULT 0,
                        eligibleTime REAL NOT NULL DEFAULT 0.0,
                        lag REAL NOT NULL DEFAULT 0.0,
                        notificationDelaySeconds INTEGER NOT NULL DEFAULT 0,
                        notificationRestSeconds INTEGER NOT NULL DEFAULT 0,
                        notificationRepeatCount INTEGER NOT NULL DEFAULT 0,
                        pinnedShare REAL,
                        internalWeight REAL,
                        quotaSeconds INTEGER NOT NULL DEFAULT 0,
                        quotaPeriodSeconds INTEGER NOT NULL DEFAULT 86400,
                        quotaPeriodStartEpoch INTEGER NOT NULL DEFAULT 0,
                        quotaUsedSeconds INTEGER NOT NULL DEFAULT 0,
                        isInterrupt INTEGER NOT NULL DEFAULT 0,
                        interruptSlot TEXT NOT NULL DEFAULT 'A',
                        category TEXT NOT NULL DEFAULT 'General',
                        createdAt INTEGER NOT NULL DEFAULT 0
                    )
                """.trimIndent())
                db.execSQL("""
                    INSERT INTO tasks_new SELECT
                        id, name, description, timeSliceSeconds, remainingSeconds,
                        vruntime, totalRunTime, priority, isCompleted, isRunning,
                        accumulatedMs, startTimeEpoch, runCount, virtualDeadline,
                        isGroup, parentId, isGroupExpanded, taskType,
                        color, eligibleTime, lag,
                        notificationDelaySeconds, notificationRestSeconds, notificationRepeatCount,
                        CAST(pinnedShare AS REAL), internalWeight,
                        quotaSeconds, quotaPeriodSeconds, quotaPeriodStartEpoch, quotaUsedSeconds,
                        isInterrupt, interruptSlot, category, createdAt
                    FROM tasks
                """.trimIndent())
                db.execSQL("DROP TABLE tasks")
                db.execSQL("ALTER TABLE tasks_new RENAME TO tasks")
            }
        }

        private val MIGRATION_15_16 = object : Migration(15, 16) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE tasks ADD COLUMN schedulerClass TEXT NOT NULL DEFAULT 'fair_sched_class'")
                db.execSQL("ALTER TABLE tasks ADD COLUMN dlRuntimeSeconds INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE tasks ADD COLUMN dlDeadlineSeconds INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE tasks ADD COLUMN dlPeriodSeconds INTEGER NOT NULL DEFAULT 0")
            }
        }

        private val MIGRATION_16_17 = object : Migration(16, 17) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE tasks ADD COLUMN dlPeriodStartEpoch INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE tasks ADD COLUMN dlRuntimeUsedSeconds INTEGER NOT NULL DEFAULT 0")
            }
        }

        private val MIGRATION_17_18 = object : Migration(17, 18) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE tasks ADD COLUMN rtPriority INTEGER NOT NULL DEFAULT 50")
                db.execSQL("ALTER TABLE tasks ADD COLUMN rtPolicy TEXT NOT NULL DEFAULT 'RR'")
                db.execSQL("ALTER TABLE tasks ADD COLUMN rtActiveDays INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE tasks ADD COLUMN rtActivationHour INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE tasks ADD COLUMN rtActivationMinute INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE tasks ADD COLUMN rtActivationSecond INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE tasks ADD COLUMN rtSliceTimeoutSeconds INTEGER NOT NULL DEFAULT 0")
            }
        }

        private val MIGRATION_18_19 = object : Migration(18, 19) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE tasks ADD COLUMN notificationResumeType TEXT NOT NULL DEFAULT 'MIDDLE'")
            }
        }

        /** version 19 → 20: load factor + load average columns */
        private val MIGRATION_19_20 = object : Migration(19, 20) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE tasks ADD COLUMN loadFactor REAL NOT NULL DEFAULT 1.0")
                db.execSQL("ALTER TABLE tasks ADD COLUMN loadAverage REAL NOT NULL DEFAULT 0.0")
                db.execSQL("ALTER TABLE tasks ADD COLUMN loadLastUpdateEpoch INTEGER NOT NULL DEFAULT 0")
            }
        }

        /** version 20 → 21: per-tab, per-slot interrupt return-to table */
        private val MIGRATION_20_21 = object : Migration(20, 21) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS interrupt_return (" +
                        "cellKey TEXT NOT NULL PRIMARY KEY, " +
                        "tab TEXT NOT NULL, " +
                        "slot TEXT NOT NULL, " +
                        "taskId TEXT NOT NULL)"
                )
            }
        }

        /** version 21 → 22: load factor inheritance flag */
        private val MIGRATION_21_22 = object : Migration(21, 22) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE tasks ADD COLUMN loadFactorInherited INTEGER NOT NULL DEFAULT 0")
            }
        }

        /** version 22 → 23: time slice inheritance flag */
        private val MIGRATION_22_23 = object : Migration(22, 23) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE tasks ADD COLUMN timeSliceInherited INTEGER NOT NULL DEFAULT 0")
            }
        }

        /**
         * version 23 → 24 — Human-effort load factor side table.
         *
         * Adds [task_load_factor] to hold the three NASA-TLX-derived slider values
         * (Cognitive, Physical, Emotional) and an enabled flag per task.
         *
         * No columns are added to [tasks]: the computed loadFactor REAL already
         * exists (added in v19) and continues to carry the result for the EWMA.
         * The slider inputs live entirely in the new side table so the tasks schema
         * stays lean and the feature can be toggled independently per task.
         *
         * Existing tasks get no row here (missing row = disabled / midpoint default),
         * which is the correct backward-compatible behaviour: they continue to use
         * loadFactor = 1.0 (v19 default) until the user opens the edit form and
         * explicitly enables the new sliders.
         */
        private val MIGRATION_23_24 = object : Migration(23, 24) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS `task_load_factor` (
                        `taskId`    TEXT    NOT NULL PRIMARY KEY,
                        `cognitive` INTEGER NOT NULL DEFAULT 4,
                        `physical`  INTEGER NOT NULL DEFAULT 4,
                        `emotional` INTEGER NOT NULL DEFAULT 4,
                        `enabled`   INTEGER NOT NULL DEFAULT 0
                    )
                """.trimIndent())
            }
        }

        /**
         * version 24 → 25 — Per-dimension EWMA state in the tasks table.
         *
         * Three NASA-TLX-derived dimensions each carry their own EWMA with a
         * physiologically-calibrated decay constant (see load/load-rule.kt in task-scheduling):
         *   Cognitive  τ =  6 h — recovers within a working day
         *   Physical   τ = 18 h — recovers with overnight sleep
         *   Emotional  τ = 60 h — lingers across 2–3 days
         *
         * All six columns default to 0.  Existing tasks rebuild per-dimension
         * history from their next run; the combined loadAverage column continues
         * to serve as the single stats-bar output during the rebuild window.
         */
        private val MIGRATION_24_25 = object : Migration(24, 25) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE tasks ADD COLUMN loadAvgCognitive       REAL    NOT NULL DEFAULT 0.0")
                db.execSQL("ALTER TABLE tasks ADD COLUMN loadLastUpdateCognitive INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE tasks ADD COLUMN loadAvgPhysical        REAL    NOT NULL DEFAULT 0.0")
                db.execSQL("ALTER TABLE tasks ADD COLUMN loadLastUpdatePhysical  INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE tasks ADD COLUMN loadAvgEmotional       REAL    NOT NULL DEFAULT 0.0")
                db.execSQL("ALTER TABLE tasks ADD COLUMN loadLastUpdateEmotional INTEGER NOT NULL DEFAULT 0")
            }
        }

        /**
         * version 25 → 26 — EWMA snapshot columns for Option B history reconstruction.
         *
         * Adds three REAL columns to both [run_log] and [run_daily]:
         *   loadSnapshotCognitive, loadSnapshotPhysical, loadSnapshotEmotional
         *
         * [run_log] snapshots are written at session end by [RunLogRepository.recordRun]
         * and cover the recent 30-day detail window.
         *
         * [run_daily] snapshots are written during compaction by
         * [RunLogRepository.compactLogToDaily] and carry the last session's EWMA
         * state for each calendar day — enabling reconstruction beyond 30 days
         * without replaying raw session data or needing current slider values.
         *
         * All columns default to 0.0.  Existing rows rebuild their snapshot history
         * from the next recorded session onward; the reconstructor handles 0-valued
         * anchors by treating them as zero-state (fully recovered), which is correct
         * for history predating this schema version.
         */
        private val MIGRATION_25_26 = object : Migration(25, 26) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // run_log: snapshot at each session end
                db.execSQL("ALTER TABLE run_log ADD COLUMN loadSnapshotCognitive REAL NOT NULL DEFAULT 0.0")
                db.execSQL("ALTER TABLE run_log ADD COLUMN loadSnapshotPhysical  REAL NOT NULL DEFAULT 0.0")
                db.execSQL("ALTER TABLE run_log ADD COLUMN loadSnapshotEmotional REAL NOT NULL DEFAULT 0.0")
                // run_daily: last-snapshot-of-day anchor for beyond-30-day reconstruction
                db.execSQL("ALTER TABLE run_daily ADD COLUMN loadSnapshotCognitive REAL NOT NULL DEFAULT 0.0")
                db.execSQL("ALTER TABLE run_daily ADD COLUMN loadSnapshotPhysical  REAL NOT NULL DEFAULT 0.0")
                db.execSQL("ALTER TABLE run_daily ADD COLUMN loadSnapshotEmotional REAL NOT NULL DEFAULT 0.0")
            }
        }

        /**
         * version 26 → 27 — Promote resumeType to a global field.
         *
         * Renames [notificationResumeType] → [resumeType] in the tasks table.
         * The column is no longer tied to the NOTIFICATION task type; it now
         * controls resume behaviour for every task type.
         *
         * RENAME COLUMN requires SQLite ≥ 3.25 (Android API 29+).
         * minSdk was raised to 31 alongside this migration so the statement is safe.
         */
        private val MIGRATION_26_27 = object : Migration(26, 27) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE tasks RENAME COLUMN notificationResumeType TO resumeType")
            }
        }

        /**
         * version 27 → 28 — Symlinks + hardlinks ("Links" feature).
         *
         * task_links       — pure pointer rows for symlinks. No relation to the
         *                     tasks table's own columns; targetTaskId/hostGroupId
         *                     are plain string references resolved at query time.
         * task_memberships — extra real placements for hardlinks. Same shape as
         *                     the subset of `tasks` columns needed for a second,
         *                     independent EEVDF/runtime context (see
         *                     [TaskMembership] doc comment for why these can't
         *                     just reuse the tasks table's own fields).
         */
        private val MIGRATION_27_28 = object : Migration(27, 28) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS task_links (
                        id TEXT NOT NULL PRIMARY KEY,
                        targetTaskId TEXT NOT NULL,
                        hostGroupId TEXT NOT NULL,
                        totalRunTime INTEGER NOT NULL DEFAULT 0,
                        runCount INTEGER NOT NULL DEFAULT 0,
                        createdAt INTEGER NOT NULL DEFAULT 0
                    )
                """.trimIndent())
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS task_memberships (
                        id TEXT NOT NULL PRIMARY KEY,
                        taskId TEXT NOT NULL,
                        groupId TEXT NOT NULL,
                        totalRunTime INTEGER NOT NULL DEFAULT 0,
                        runCount INTEGER NOT NULL DEFAULT 0,
                        vruntime REAL NOT NULL DEFAULT 0.0,
                        eligibleTime REAL NOT NULL DEFAULT 0.0,
                        virtualDeadline REAL NOT NULL DEFAULT 0.0,
                        lag REAL NOT NULL DEFAULT 0.0,
                        createdAt INTEGER NOT NULL DEFAULT 0
                    )
                """.trimIndent())
            }
        }

        /**
         * version 28 → 29 — hardlink accounting rework: totalRunTime/runCount
         * became SHARED (live only on the real `tasks` row, never per-
         * placement) and eligibleTime/virtualDeadline/lag turned out to be
         * pure functions of vruntime (recomputed fresh, never independently
         * stored) — see TaskMembership's doc comment for the full reasoning.
         *
         * SQLite has no DROP COLUMN before 3.35, and even where it exists,
         * changing a table's shape safely still means the standard rebuild
         * pattern: create the new shape under a temp name, copy every row's
         * SURVIVING columns across (id/taskId/groupId/vruntime/createdAt —
         * every hardlink's placement-relative vruntime is preserved exactly;
         * only the retired columns are left behind), drop the old table, then
         * rename. No data is lost for anything this entity still tracks.
         */
        private val MIGRATION_28_29 = object : Migration(28, 29) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS task_memberships_new (
                        id TEXT NOT NULL PRIMARY KEY,
                        taskId TEXT NOT NULL,
                        groupId TEXT NOT NULL,
                        vruntime REAL NOT NULL DEFAULT 0.0,
                        createdAt INTEGER NOT NULL DEFAULT 0
                    )
                """.trimIndent())
                db.execSQL("""
                    INSERT INTO task_memberships_new (id, taskId, groupId, vruntime, createdAt)
                    SELECT id, taskId, groupId, vruntime, createdAt FROM task_memberships
                """.trimIndent())
                db.execSQL("DROP TABLE task_memberships")
                db.execSQL("ALTER TABLE task_memberships_new RENAME TO task_memberships")
            }
        }

        /**
         * version 29 → 30: task sleep / wake.
         *
         * Three columns on [tasks] (a deliberate, justified widening — see
         * TaskSchemaFreezeTest): the hide check reads sleepUntilEpoch on every
         * list refresh, and multi-user sync carries the row as-is.
         *   sleepDurationSeconds — user-chosen sleep length, 0 = unset
         *   sleepUntilEpoch      — wake time (epoch ms), 0 = awake
         *   sleepLag             — EEVDF lag saved at sleep, restored on wake
         * Existing rows default to awake / no duration, so nothing changes for
         * them until the user sleeps something.
         */
        private val MIGRATION_29_30 = object : Migration(29, 30) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE tasks ADD COLUMN sleepDurationSeconds INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE tasks ADD COLUMN sleepUntilEpoch INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE tasks ADD COLUMN sleepLag REAL NOT NULL DEFAULT 0.0")
            }
        }

        /**
         * version 30 → 31 — hardlink ACL: hide chosen DIRECT children of a
         * hardlinked group when it is viewed through one specific placement.
         *
         * membership_acl            — one row per (placement, direct child),
         *                             composite primary key. No row means "follow
         *                             the placement's newChildrenHidden default".
         * task_memberships.newChildrenHidden — that default (0 = visible).
         *
         * Existing placements keep showing every child: no ACL rows exist yet
         * and the new column defaults to 0.
         */
        private val MIGRATION_30_31 = object : Migration(30, 31) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS membership_acl (
                        membershipId TEXT NOT NULL,
                        childKey TEXT NOT NULL,
                        hidden INTEGER NOT NULL,
                        PRIMARY KEY(membershipId, childKey)
                    )
                """.trimIndent())
                db.execSQL("ALTER TABLE task_memberships ADD COLUMN newChildrenHidden INTEGER NOT NULL DEFAULT 0")
            }
        }

        /**
         * version 31 → 32 — group semaphore.
         *
         * Four columns on [tasks] (a deliberate, justified widening — see
         * TaskSchemaFreezeTest: the hide check reads them on EVERY list refresh,
         * exactly like the sleep columns, and multi-user sync carries the row as-is):
         *   semaphoreEnabled  — on a group: the semaphore is active
         *   semaphoreLimit    — on a group: number of slots (default 4)
         *   semaphoreHeld     — on a child: it holds one of its parent's slots
         *   semaphoreQueuedAt — on a child: arrival stamp that orders the FIFO queue
         * Existing rows default to "no semaphore", so nothing changes for them
         * until the user switches one on.
         */
        private val MIGRATION_31_32 = object : Migration(31, 32) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE tasks ADD COLUMN semaphoreEnabled INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE tasks ADD COLUMN semaphoreLimit INTEGER NOT NULL DEFAULT 4")
                db.execSQL("ALTER TABLE tasks ADD COLUMN semaphoreHeld INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE tasks ADD COLUMN semaphoreQueuedAt INTEGER NOT NULL DEFAULT 0")
            }
        }

        /**
         * version 32 → 33 — scheduled wake (`task-wake` capability).
         *
         * Two NEW tables, nothing added to `tasks`:
         *   task_wake   — one row per task: wake profile + armed time + phase
         *   wake_return — the preempt return stack (wake task → task to go back to)
         * Both are device-local (excluded from multi-device sync). No data to carry over.
         */
        private val MIGRATION_32_33 = object : Migration(32, 33) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `task_wake` (" +
                        "`taskId` TEXT NOT NULL, `profile` TEXT NOT NULL, `mode` TEXT NOT NULL, " +
                        "`targetEpochMs` INTEGER NOT NULL, `phase` TEXT NOT NULL, PRIMARY KEY(`taskId`))"
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `wake_return` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `wakeTaskId` TEXT NOT NULL, " +
                        "`returnTaskId` TEXT NOT NULL, `createdAt` INTEGER NOT NULL)"
                )
            }
        }

        /**
         * version 40 → 41 — adds `vrt_move` (see [VrtMoveRow]). Every task and hardlink begins with the VRT it has, so no number changes. The
         * same row has the same id on every device; after the first sync all have one of them, and count the runs since then.
         */
        private val MIGRATION_40_41 = object : Migration(40, 41) {
            override fun migrate(db: SupportSQLiteDatabase) = VRT_MOVE_SQL.forEach { db.execSQL(it) }
        }

        internal val VRT_MOVE_SQL = listOf(
            "CREATE TABLE IF NOT EXISTS `vrt_move` (`id` TEXT NOT NULL, `place` TEXT NOT NULL, `at` INTEGER NOT NULL, " +
                "`shift` REAL NOT NULL, `weight` REAL NOT NULL, `reason` TEXT NOT NULL, PRIMARY KEY(`id`))",
            "CREATE INDEX IF NOT EXISTS `index_vrt_move_place` ON `vrt_move` (`place`)",
            "INSERT INTO vrt_move (id, place, at, shift, weight, reason) SELECT 'begin:' || id, id, " +
                "CAST((julianday('now') - 2440587.5) * 86400000.0 AS INTEGER), vruntime, COALESCE(internalWeight, priority), 'begin' FROM tasks",
            "INSERT INTO vrt_move (id, place, at, shift, weight, reason) SELECT 'begin:' || m.id, m.id, " +
                "CAST((julianday('now') - 2440587.5) * 86400000.0 AS INTEGER), m.vruntime, COALESCE(t.internalWeight, t.priority), 'begin' " +
                "FROM task_memberships AS m JOIN tasks AS t ON t.id = m.taskId",
        )

        /** version 39 → 40 — adds `setting` (see [Setting]). Empty at first; `SettingKeeper` fills it at the next start. Nothing existing changes. */
        private val MIGRATION_39_40 = object : Migration(39, 40) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `setting` (`name` TEXT NOT NULL, `reach` TEXT NOT NULL, `value` TEXT NOT NULL, " +
                        "`changedAt` INTEGER NOT NULL, PRIMARY KEY(`name`, `reach`))"
                )
            }
        }

        /** version 38 → 39 — adds `clock_match` and `place_device` (see [SharedClock]). Both start empty; nothing existing changes. */
        private val MIGRATION_38_39 = object : Migration(38, 39) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `clock_match` (" +
                        "`id` TEXT NOT NULL, `a` TEXT NOT NULL, `aBoot` INTEGER NOT NULL, `aElapsed` INTEGER NOT NULL, `aAt` INTEGER NOT NULL, " +
                        "`b` TEXT NOT NULL, `bBoot` INTEGER NOT NULL, `bElapsed` INTEGER NOT NULL, `bAt` INTEGER NOT NULL, " +
                        "`errorMs` INTEGER NOT NULL, PRIMARY KEY(`id`))"
                )
                db.execSQL("CREATE TABLE IF NOT EXISTS `place_device` (`place` TEXT NOT NULL, `device` TEXT NOT NULL, PRIMARY KEY(`place`))")
            }
        }

        /** version 37 → 38 — adds `timeline_run` and `total_base` (see [TimelineLedger]) and `presses.door`. Nothing existing is rewritten. */
        private val MIGRATION_37_38 = object : Migration(37, 38) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `presses` ADD COLUMN `door` TEXT NOT NULL DEFAULT ''")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `timeline_run` (" +
                        "`id` TEXT NOT NULL, `taskId` TEXT NOT NULL, `startEpoch` INTEGER NOT NULL, `endEpoch` INTEGER NOT NULL, " +
                        "`durationSecs` INTEGER NOT NULL, `prevTaskId` TEXT, `weekDay` INTEGER NOT NULL, `groups` TEXT NOT NULL, " +
                        "`loadSnapshotCognitive` REAL NOT NULL, `loadSnapshotPhysical` REAL NOT NULL, `loadSnapshotEmotional` REAL NOT NULL, " +
                        "PRIMARY KEY(`id`))"
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_timeline_run_taskId` ON `timeline_run` (`taskId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_timeline_run_startEpoch` ON `timeline_run` (`startEpoch`)")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `total_base` (" +
                        "`beginId` TEXT NOT NULL, `taskId` TEXT NOT NULL, `seconds` INTEGER NOT NULL, `runs` INTEGER NOT NULL, " +
                        "PRIMARY KEY(`beginId`, `taskId`))"
                )
            }
        }

        /** version 36 → 37 — adds `presses` (see [Press]). A table of its own, empty at first: nothing existing changes. */
        private val MIGRATION_36_37 = object : Migration(36, 37) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `presses` (" +
                        "`id` TEXT NOT NULL, `place` TEXT NOT NULL, `number` INTEGER NOT NULL, `at` INTEGER NOT NULL, " +
                        "`elapsed` INTEGER NOT NULL, `boot` INTEGER NOT NULL, `action` TEXT NOT NULL, `taskId` TEXT NOT NULL, " +
                        "`limitMs` INTEGER NOT NULL, `device` TEXT NOT NULL, `profile` INTEGER NOT NULL, PRIMARY KEY(`id`))"
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_presses_at` ON `presses` (`at`)")
            }
        }

        /**
         * version 35 → 36 — adds `call_switch_mode`, the saved green / blue mode of the phone-call switch (see [CallSwitchMode]).
         * A table of its own with no row: nothing existing changes, and "no row" means green, the old behaviour.
         */
        private val MIGRATION_35_36 = object : Migration(35, 36) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `call_switch_mode` (" +
                        "`id` INTEGER NOT NULL, `enabled` INTEGER NOT NULL, PRIMARY KEY(`id`))"
                )
            }
        }

        /**
         * version 34 → 35 — adds `task_fork`, the "forked from" link of every forked task (see [TaskFork]).
         * A table of its own: `tasks` is untouched, so nothing is rebuilt and no existing row changes.
         */
        private val MIGRATION_34_35 = object : Migration(34, 35) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `task_fork` (" +
                        "`taskId` TEXT NOT NULL, `parentTaskId` TEXT NOT NULL, " +
                        "`createdAt` INTEGER NOT NULL, PRIMARY KEY(`taskId`))"
                )
            }
        }

        /**
         * version 33 → 34 — `tasks.category` becomes `tasks.identity` (`kind:id`).
         *
         * One column replaced by one column, so `tasks` does not get wider (see
         * TaskSchemaFreezeTest). SQLite on API 31 cannot reliably DROP COLUMN, so the
         * table is rebuilt the same way MIGRATION_14_15 did it.
         *
         * Every existing task and group becomes `undefined:N`, numbered from 101
         * (1–100 are reserved for the system, see IdentityRules) in creation order.
         * The old free-text category is dropped — it had no place in the new model.
         * `identity` is DEFAULT '' so a task that arrives from another device through
         * sync (which does not carry identities) is valid until repairIdentities() runs.
         */
        private val MIGRATION_33_34 = object : Migration(33, 34) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE `tasks_new` (" +
                        "`id` TEXT NOT NULL, " +
                        "`name` TEXT NOT NULL, " +
                        "`description` TEXT NOT NULL, " +
                        "`priority` INTEGER NOT NULL, " +
                        "`timeSliceSeconds` INTEGER NOT NULL, " +
                        "`timeSliceInherited` INTEGER NOT NULL, " +
                        "`identity` TEXT NOT NULL DEFAULT '', " +
                        "`color` INTEGER NOT NULL, " +
                        "`parentId` TEXT, " +
                        "`isGroup` INTEGER NOT NULL, " +
                        "`isGroupExpanded` INTEGER NOT NULL, " +
                        "`vruntime` REAL NOT NULL, " +
                        "`eligibleTime` REAL NOT NULL, " +
                        "`virtualDeadline` REAL NOT NULL, " +
                        "`lag` REAL NOT NULL, " +
                        "`remainingSeconds` INTEGER NOT NULL, " +
                        "`isRunning` INTEGER NOT NULL, " +
                        "`isCompleted` INTEGER NOT NULL, " +
                        "`totalRunTime` INTEGER NOT NULL, " +
                        "`runCount` INTEGER NOT NULL, " +
                        "`isInterrupt` INTEGER NOT NULL, " +
                        "`interruptSlot` TEXT NOT NULL, " +
                        "`taskType` TEXT NOT NULL, " +
                        "`notificationDelaySeconds` INTEGER NOT NULL, " +
                        "`notificationRestSeconds` INTEGER NOT NULL, " +
                        "`notificationRepeatCount` INTEGER NOT NULL, " +
                        "`resumeType` TEXT NOT NULL, " +
                        "`accumulatedMs` INTEGER NOT NULL, " +
                        "`startTimeEpoch` INTEGER NOT NULL, " +
                        "`pinnedShare` REAL, " +
                        "`internalWeight` REAL, " +
                        "`createdAt` INTEGER NOT NULL, " +
                        "`quotaSeconds` INTEGER NOT NULL, " +
                        "`quotaPeriodSeconds` INTEGER NOT NULL, " +
                        "`quotaPeriodStartEpoch` INTEGER NOT NULL, " +
                        "`quotaUsedSeconds` INTEGER NOT NULL, " +
                        "`schedulerClass` TEXT NOT NULL, " +
                        "`dlRuntimeSeconds` INTEGER NOT NULL, " +
                        "`dlDeadlineSeconds` INTEGER NOT NULL, " +
                        "`dlPeriodSeconds` INTEGER NOT NULL, " +
                        "`dlPeriodStartEpoch` INTEGER NOT NULL, " +
                        "`dlRuntimeUsedSeconds` INTEGER NOT NULL, " +
                        "`rtPriority` INTEGER NOT NULL, " +
                        "`rtPolicy` TEXT NOT NULL, " +
                        "`rtActiveDays` INTEGER NOT NULL, " +
                        "`rtActivationHour` INTEGER NOT NULL, " +
                        "`rtActivationMinute` INTEGER NOT NULL, " +
                        "`rtActivationSecond` INTEGER NOT NULL, " +
                        "`rtSliceTimeoutSeconds` INTEGER NOT NULL, " +
                        "`loadFactor` REAL NOT NULL, " +
                        "`loadFactorInherited` INTEGER NOT NULL, " +
                        "`loadAverage` REAL NOT NULL, " +
                        "`loadLastUpdateEpoch` INTEGER NOT NULL, " +
                        "`loadAvgCognitive` REAL NOT NULL, " +
                        "`loadLastUpdateCognitive` INTEGER NOT NULL, " +
                        "`loadAvgPhysical` REAL NOT NULL, " +
                        "`loadLastUpdatePhysical` INTEGER NOT NULL, " +
                        "`loadAvgEmotional` REAL NOT NULL, " +
                        "`loadLastUpdateEmotional` INTEGER NOT NULL, " +
                        "`sleepDurationSeconds` INTEGER NOT NULL, " +
                        "`sleepUntilEpoch` INTEGER NOT NULL, " +
                        "`sleepLag` REAL NOT NULL, " +
                        "`semaphoreEnabled` INTEGER NOT NULL, " +
                        "`semaphoreLimit` INTEGER NOT NULL, " +
                        "`semaphoreHeld` INTEGER NOT NULL, " +
                        "`semaphoreQueuedAt` INTEGER NOT NULL, " +
                        "PRIMARY KEY(`id`))"
                )
                db.execSQL("""
                    INSERT INTO tasks_new (
                        id, name, description, priority, timeSliceSeconds, timeSliceInherited, identity, color,
                        parentId, isGroup, isGroupExpanded, vruntime, eligibleTime, virtualDeadline, lag,
                        remainingSeconds, isRunning, isCompleted, totalRunTime, runCount, isInterrupt, interruptSlot,
                        taskType, notificationDelaySeconds, notificationRestSeconds, notificationRepeatCount,
                        resumeType, accumulatedMs, startTimeEpoch, pinnedShare, internalWeight, createdAt,
                        quotaSeconds, quotaPeriodSeconds, quotaPeriodStartEpoch, quotaUsedSeconds, schedulerClass,
                        dlRuntimeSeconds, dlDeadlineSeconds, dlPeriodSeconds, dlPeriodStartEpoch, dlRuntimeUsedSeconds,
                        rtPriority, rtPolicy, rtActiveDays, rtActivationHour, rtActivationMinute, rtActivationSecond,
                        rtSliceTimeoutSeconds, loadFactor, loadFactorInherited, loadAverage, loadLastUpdateEpoch,
                        loadAvgCognitive, loadLastUpdateCognitive, loadAvgPhysical, loadLastUpdatePhysical,
                        loadAvgEmotional, loadLastUpdateEmotional, sleepDurationSeconds, sleepUntilEpoch, sleepLag,
                        semaphoreEnabled, semaphoreLimit, semaphoreHeld, semaphoreQueuedAt
                    ) SELECT
                        id, name, description, priority, timeSliceSeconds, timeSliceInherited,
                        'undefined:' || (100 + ROW_NUMBER() OVER (ORDER BY createdAt ASC, rowid ASC)), color, parentId,
                        isGroup, isGroupExpanded, vruntime, eligibleTime, virtualDeadline, lag, remainingSeconds,
                        isRunning, isCompleted, totalRunTime, runCount, isInterrupt, interruptSlot, taskType,
                        notificationDelaySeconds, notificationRestSeconds, notificationRepeatCount, resumeType,
                        accumulatedMs, startTimeEpoch, pinnedShare, internalWeight, createdAt, quotaSeconds,
                        quotaPeriodSeconds, quotaPeriodStartEpoch, quotaUsedSeconds, schedulerClass, dlRuntimeSeconds,
                        dlDeadlineSeconds, dlPeriodSeconds, dlPeriodStartEpoch, dlRuntimeUsedSeconds, rtPriority,
                        rtPolicy, rtActiveDays, rtActivationHour, rtActivationMinute, rtActivationSecond,
                        rtSliceTimeoutSeconds, loadFactor, loadFactorInherited, loadAverage, loadLastUpdateEpoch,
                        loadAvgCognitive, loadLastUpdateCognitive, loadAvgPhysical, loadLastUpdatePhysical,
                        loadAvgEmotional, loadLastUpdateEmotional, sleepDurationSeconds, sleepUntilEpoch, sleepLag,
                        semaphoreEnabled, semaphoreLimit, semaphoreHeld, semaphoreQueuedAt
                    FROM tasks
                """.trimIndent())
                db.execSQL("DROP TABLE tasks")
                db.execSQL("ALTER TABLE tasks_new RENAME TO tasks")
            }
        }

        fun getDatabase(context: Context): TaskDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    TaskDatabase::class.java,
                    DB_NAME
                )
                    .addMigrations(
                        MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5,
                        MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9,
                        MIGRATION_9_10, MIGRATION_10_11, MIGRATION_11_12, MIGRATION_12_13,
                        MIGRATION_13_14, MIGRATION_14_15, MIGRATION_15_16, MIGRATION_16_17,
                        MIGRATION_17_18, MIGRATION_18_19, MIGRATION_19_20, MIGRATION_20_21,
                        MIGRATION_21_22, MIGRATION_22_23, MIGRATION_23_24, MIGRATION_24_25,
                        MIGRATION_25_26, MIGRATION_26_27, MIGRATION_27_28, MIGRATION_28_29,
                        MIGRATION_29_30, MIGRATION_30_31, MIGRATION_31_32, MIGRATION_32_33,
                        MIGRATION_33_34, MIGRATION_34_35, MIGRATION_35_36, MIGRATION_36_37, MIGRATION_37_38, MIGRATION_38_39, MIGRATION_39_40, MIGRATION_40_41,
                    )
                    .build()
                INSTANCE = instance
                instance
            }
        }

        fun getDatabaseFile(context: Context): File = context.getDatabasePath(DB_NAME)

        @Suppress("UNUSED_PARAMETER")
        fun checkpointWal(context: Context) {
            synchronized(this) {
                try {
                    INSTANCE?.openHelper?.writableDatabase
                        ?.execSQL("PRAGMA wal_checkpoint(TRUNCATE)")
                } catch (_: Exception) { /* ignore */ }
            }
        }

        @Suppress("UNUSED_PARAMETER")
        fun checkpointAndClose(context: Context) {
            synchronized(this) {
                try {
                    INSTANCE?.let { db ->
                        db.openHelper.writableDatabase
                            .execSQL("PRAGMA wal_checkpoint(TRUNCATE)")
                    }
                } catch (_: Exception) { /* ignore if already closed */ }
                INSTANCE?.close()
                INSTANCE = null
            }
        }
    }
}
