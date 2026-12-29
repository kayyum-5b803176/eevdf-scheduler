package com.eevdf.capabilities.navigationroutes

import android.content.Context
import android.content.Intent

/**
 * The single place where one screen learns how to reach another.
 *
 * WHY STRINGS INSTEAD OF `Activity::class.java`
 * ---------------------------------------------
 * A direct class reference is a compile-time dependency. `MainActivity` knowing
 * `StatsActivity::class.java` is exactly the edge that stops `:feature:task`
 * and `:feature:stats` from becoming separate Gradle modules — a module cannot
 * depend on a sibling it is not allowed to depend on.
 *
 * Resolving by class NAME breaks that link. Every screen depends on this one
 * object; no screen depends on another screen. When Phase 2 promotes the
 * feature packages to real modules, navigation keeps working with no changes.
 *
 * THE TRADE-OFF, AND HOW IT IS COVERED
 * ------------------------------------
 * Strings are not checked by the compiler, so renaming or moving an Activity
 * would fail at runtime instead of at build time. `AppRoutesTest` closes that
 * hole: it resolves every constant below with `Class.forName` and asserts each
 * one is a real Activity subclass. Rename a screen without updating this file
 * and the unit test fails — same feedback the compiler would have given, one
 * test run later.
 *
 * ADDING A SCREEN
 * ---------------
 * Add a constant, add an `Intent` factory, add it to [ALL_ROUTES]. That is the
 * only shared file a new screen touches.
 */
public object AppRoutes {

    public const val MAIN: String        = "com.eevdf.capabilities.tasklistscreen.MainActivity"
    public const val ADD_TASK: String    = "com.eevdf.capabilities.addtaskscreen.AddTaskActivity"
    public const val STATS: String       = "com.eevdf.capabilities.statsscreens.StatsActivity"
    public const val SETTINGS: String    = "com.eevdf.capabilities.settingsscreens.SettingsActivity"
    public const val BACKUP: String      = "com.eevdf.capabilities.backuprestore.DataBackupActivity"
    public const val AUTO_SWITCH: String = "com.eevdf.capabilities.callautoswitch.AutoSwitchActivity"
    public const val SYNC: String        = "com.eevdf.capabilities.multidevicesync.MultiUserSyncActivity"
    public const val LINKS: String       = "com.eevdf.capabilities.linksscreen.LinksActivity"
    public const val FORK: String        = "com.eevdf.capabilities.forkscreen.ForkActivity"
    public const val BUS_LOG: String   = "com.eevdf.capabilities.buslog.BusLogActivity"
    public const val TIMELINE: String  = "com.eevdf.capabilities.timelinescreen.TimelineActivity"
    public const val BUBBLE_CALIBRATION: String = "com.eevdf.capabilities.accessibility.BubbleCalibrationActivity"
    public const val FILE_MANAGER: String = "com.eevdf.capabilities.filemanager.FileManagerActivity"
    public const val SHUTDOWN_COMMANDS: String = "com.eevdf.capabilities.shutdown.ShutdownCommandsActivity"

    /** Every route, for the resolution test. Keep in step with the constants. */
    public val ALL_ROUTES: List<String> = listOf(MAIN, ADD_TASK, STATS, SETTINGS, BACKUP, AUTO_SWITCH, SYNC, LINKS, FORK, BUS_LOG, TIMELINE, BUBBLE_CALIBRATION, FILE_MANAGER, SHUTDOWN_COMMANDS)

    /**
     * Builds an explicit Intent for [className] within this application.
     *
     * Explicit — `setClassName` with the app's own package — so this is not an
     * implicit intent and cannot be intercepted by another app.
     */
    public fun intent(context: Context, className: String): Intent =
        Intent().setClassName(context.packageName, className)

    public fun main(context: Context): Intent = intent(context, MAIN)
    public fun addTask(context: Context): Intent = intent(context, ADD_TASK)
    public fun stats(context: Context): Intent = intent(context, STATS)
    public fun settings(context: Context): Intent = intent(context, SETTINGS)
    public fun backup(context: Context): Intent = intent(context, BACKUP)
    public fun autoSwitch(context: Context): Intent = intent(context, AUTO_SWITCH)
    public fun sync(context: Context): Intent = intent(context, SYNC)
    public fun links(context: Context): Intent = intent(context, LINKS)
    public fun fork(context: Context): Intent = intent(context, FORK)
    public fun busLog(context: Context): Intent = intent(context, BUS_LOG)
    public fun timeline(context: Context): Intent = intent(context, TIMELINE)

    public fun shutdownCommands(context: Context): Intent = intent(context, SHUTDOWN_COMMANDS)

    /** The in-app file manager. Callers use [FileManagerRoute.intent], which fills in what to show and what to return. */
    public fun fileManager(context: Context): Intent = intent(context, FILE_MANAGER)

    /** The hover bubble's position screen (in `accessibility`), for one orientation. The extra name is that screen's. */
    public fun bubbleCalibration(context: Context, landscape: Boolean): Intent =
        intent(context, BUBBLE_CALIBRATION).putExtra("extra_landscape", landscape)
}
