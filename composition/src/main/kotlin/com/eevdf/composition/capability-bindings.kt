package com.eevdf.composition

import android.app.AlarmManager
import android.app.NotificationManager
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.SharedPreferences
import android.os.Vibrator
import androidx.core.content.getSystemService
import com.eevdf.capabilities.accessibility.AccessibilityStatus
import com.eevdf.capabilities.alarmringer.AlarmCommandHandler
import com.eevdf.capabilities.alarmringer.TimerExpiryHandler
import com.eevdf.capabilities.callautoswitch.CallSwitchHandler
import com.eevdf.capabilities.callautoswitch.OverlayCommandHandler
import com.eevdf.capabilities.sound.SoundCueHandler
import com.eevdf.capabilities.vibration.VibrationCueHandler
import com.eevdf.capabilities.featuretoggles.FeatureFlags
import com.eevdf.capabilities.featuretoggles.SharedPrefsFeatureFlags
import com.eevdf.capabilities.adb.AdbEndpoints
import com.eevdf.capabilities.shutdown.ShutdownEndpoints
import com.eevdf.capabilities.bluetooth.BluetoothConnections
import com.eevdf.capabilities.multidevicesync.DeviceChannel
import com.eevdf.capabilities.multidevicesync.DeviceChannels
import com.eevdf.capabilities.multidevicesync.SyncCoordinator
import com.eevdf.capabilities.appforeground.AppForegroundTracker
import com.eevdf.capabilities.bootreceiver.BootRestorer
import com.eevdf.capabilities.foregroundservice.ForegroundNotificationFactory
import com.eevdf.capabilities.foregroundservice.ForegroundServiceController
import com.eevdf.capabilities.notification.NotificationCancelHandler
import com.eevdf.capabilities.notification.NotificationContentBuilder
import com.eevdf.capabilities.notification.NotificationPostHandler
import com.eevdf.capabilities.runhistory.RunLogDao
import com.eevdf.capabilities.runhistory.RunLogRepository
import com.eevdf.capabilities.runhistory.TaskSavedCompactionHandler
import com.eevdf.capabilities.settingsstorage.contract.AppPreferences
import com.eevdf.capabilities.taskstorage.InterruptReturnDao
import com.eevdf.capabilities.taskstorage.MembershipAclDao
import com.eevdf.capabilities.taskstorage.TaskDao
import com.eevdf.capabilities.taskstorage.TaskDatabase
import com.eevdf.capabilities.taskstorage.TaskLinkDao
import com.eevdf.capabilities.taskstorage.TaskLoadFactorDao
import com.eevdf.capabilities.taskstorage.TaskRepository
import com.eevdf.capabilities.taskstorage.TaskForkDao
import com.eevdf.capabilities.taskstorage.CallSwitchModeDao
import com.eevdf.capabilities.settingsstorage.SettingKeeper
import com.eevdf.capabilities.taskstorage.BackupCopyResponder
import com.eevdf.capabilities.taskstorage.CallSwitchModeResponder
import com.eevdf.capabilities.taskstorage.PressResponder
import com.eevdf.capabilities.taskstorage.TaskWakeDao
import com.eevdf.capabilities.taskwake.WakeCoordinator
import com.eevdf.capabilities.timercard.TimerCardController
import com.eevdf.capabilities.taskstorage.TaskMembershipDao
import com.eevdf.capabilities.taskstorage.logic.BackupCheckpointHandler
import com.eevdf.kernel.clock.Clock
import com.eevdf.kernel.clock.SystemClock
import com.eevdf.kernel.eventbus.BusLog
import com.eevdf.kernel.eventbus.EventBus
import com.eevdf.kernel.network.AccessRules
import com.eevdf.kernel.network.CoreRouter
import com.eevdf.kernel.supervisor.HealthMonitor
import com.eevdf.kernel.supervisor.Supervisor
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/**
 * THE composition layer. The only place allowed to know the full list of
 * capabilities that exist (rule 6).
 *
 * It wires; it never computes. Every function here either hands back a kernel
 * singleton, an Android system service, or constructs a capability's bus
 * subscriber. There is no business logic in this file and none should be added
 * — if a binding needs a decision made, that decision belongs in the capability
 * that owns it.
 *
 * ADDING CAPABILITY N+1: add one `@Provides` here for its bus subscriber (if it
 * has one) and one line in `settings.gradle.kts`. Nothing in `kernel/` and
 * nothing in any existing capability changes. That is the property the whole
 * redesign exists to buy.
 *
 * REPLACES five separate DI modules that used to live in `app/di/`:
 *   - AppCoreModule      -> the feature-flag bindings below
 *   - DatabaseModule     -> the Room/DAO bindings below
 *   - PlatformModule     -> the Android system-service bindings below
 *   - KernelModule       -> the kernel + subscriber bindings below
 *   - RepositoryModule   -> deleted, not merged. It contained ZERO bindings:
 *                           every repository uses an `@Inject` constructor, so
 *                           the file was pure documentation of that fact.
 *   - SchedulerModule    -> deleted, not merged. Same: zero bindings, pure
 *                           documentation.
 */
@Module
@InstallIn(SingletonComponent::class)
object CapabilityBindings {

    // ── kernel ───────────────────────────────────────────────────────────────

    @Provides
    @Singleton
    fun provideHealthMonitor(): HealthMonitor = HealthMonitor()

    @Provides
    @Singleton
    fun provideSupervisor(healthMonitor: HealthMonitor): Supervisor = Supervisor(healthMonitor)

    @Provides
    @Singleton
    fun provideEventBus(supervisor: Supervisor, log: BusLog): EventBus = EventBus(supervisor, log).also { it.declare(AllManifests.all) }

    /** The one bus log the old bus and the packet network both write to, so the Traffic tab shows both. */
    @Provides
    @Singleton
    fun provideBusLog(): BusLog = BusLog()

    /** The packet network's core (7.32.0). Its access rules are the manifests' `calls` and `serves`. */
    @Provides
    @Singleton
    fun provideCoreRouter(supervisor: Supervisor, log: BusLog): CoreRouter =
        CoreRouter(supervisor, log, AccessRules.fromManifests(AllManifests.all))

    @Provides
    @Singleton
    fun provideClock(): Clock = SystemClock()

    // ── capability bus subscribers ───────────────────────────────────────────
    // Constructing each of these registers its subscriptions. They are
    // requested once at startup from ApplicationEntry so a publisher can never
    // fire before its subscriber exists.

    /** task-storage: checkpoints/closes Room on backup export/import. */
    @Provides
    @Singleton
    fun provideBackupCheckpointHandler(
        @ApplicationContext context: Context,
        bus: EventBus,
    ): BackupCheckpointHandler = BackupCheckpointHandler(context, bus)

    /** alarm-ringer: the 6 alarm command topics. */
    @Provides
    @Singleton
    fun provideAlarmCommandHandler(
        @ApplicationContext context: Context,
        bus: EventBus,
        net: CoreRouter,
        clock: Clock,
    ): AlarmCommandHandler = AlarmCommandHandler(context, bus, net, clock)

    /** accessibility: answers `accessibility.status-requested` (is the service on). Built at process start. */
    @Provides
    @Singleton
    fun provideAccessibilityStatus(
        @ApplicationContext context: Context,
        bus: EventBus,
    ): AccessibilityStatus = AccessibilityStatus(context, bus)

    /** call-autoswitch: the hover bubble's brain (call events + timer state in, `accessibility.bubble-wanted` out). */
    @Provides
    @Singleton
    fun provideOverlayCommandHandler(
        @ApplicationContext context: Context,
        bus: EventBus,
        callSwitch: CallSwitchHandler,
    ): OverlayCommandHandler = OverlayCommandHandler(context, bus, callSwitch)

    /**
     * multi-device-sync: the one object that reacts to task.changed,
     * app.foreground-changed, sync.now-requested and backup.restore-requested
     * (v6.38.0 — replaces TaskSavedSyncHandler and the MultiUserSyncManager
     * global object). Also injected into that capability's own settings
     * screen; no other capability holds a reference to it.
     */
    @Provides
    @Singleton
    fun provideSyncCoordinator(
        @ApplicationContext context: Context,
        bus: EventBus,
        net: CoreRouter,
        clock: Clock,
        bluetooth: BluetoothConnections,
        adb: AdbEndpoints,
    ): SyncCoordinator = SyncCoordinator(
        context,
        bus,
        net,
        clock,
        // The one place the sync meets bluetooth, and adb for the other users of this phone: the bytes of a connection are a stream,
        // which no message can carry, so the sync asks for them through its own interface. Everything else goes over the bus.
        DeviceChannels { id -> bluetooth.open(id)?.let { DeviceChannel(it.input, it.output, it::close) } },
        DeviceChannels { id -> adb.open(id)?.let { DeviceChannel(it.input, it.output, it::close) } },
    )

    /** bluetooth: the one owner of the radio; answers radio, devices, listening and connection over the packet network. */
    @Provides
    @Singleton
    fun provideBluetoothConnections(
        @ApplicationContext context: Context,
        net: CoreRouter,
    ): BluetoothConnections = BluetoothConnections(context, net)

    /** adb: talks to this app in the other users of the phone; answers permission and users over the packet network. */
    @Provides
    @Singleton
    fun provideAdb(@ApplicationContext context: Context, net: CoreRouter): AdbEndpoints = AdbEndpoints(context, net)

    /** shutdown: turns the whole app off when asked. */
    @Provides
    @Singleton
    fun provideShutdown(@ApplicationContext context: Context, net: CoreRouter, clock: Clock): ShutdownEndpoints = ShutdownEndpoints(context, net, clock)

    /** run-history: opportunistic tier-compaction check each time tasks are saved. */
    @Provides
    @Singleton
    fun provideTaskSavedCompactionHandler(
        runLog: RunLogRepository,
        net: CoreRouter,
    ): TaskSavedCompactionHandler = TaskSavedCompactionHandler(runLog, net)

    /** sound: plays/stops alarm sound on alarm.changed, plays cue sounds. */
    @Provides
    @Singleton
    fun provideSoundCueHandler(
        @ApplicationContext context: Context,
        bus: EventBus,
        net: CoreRouter,
    ): SoundCueHandler = SoundCueHandler(context, bus, net)

    /** vibration: vibrates/stops on alarm.changed, plays pattern previews. */
    @Provides
    @Singleton
    fun provideVibrationCueHandler(
        @ApplicationContext context: Context,
        bus: EventBus,
        net: CoreRouter,
    ): VibrationCueHandler = VibrationCueHandler(context, bus, net)

    /** notification: cancels a notification on notification.cancel-requested. */
    @Provides
    @Singleton
    fun provideNotificationCancelHandler(
        @ApplicationContext context: Context,
        bus: EventBus,
    ): NotificationCancelHandler = NotificationCancelHandler(context, bus)

    /** notification: posts / updates a notification on notification.post-requested. */
    @Provides
    @Singleton
    fun provideNotificationPostHandler(
        @ApplicationContext context: Context,
        bus: EventBus,
    ): NotificationPostHandler = NotificationPostHandler(context, bus)

    /** foreground-service: owns the one foreground service; handles foreground-service.start/stop-requested. */
    @Provides
    @Singleton
    fun provideForegroundServiceController(
        @ApplicationContext context: Context,
        bus: EventBus,
        net: CoreRouter,
    ): ForegroundServiceController = ForegroundServiceController(
        context,
        bus,
        net,
        // The one place the foreground-service and notification capabilities meet: the service asks for
        // a finished Notification through its own interface, and this is the notification capability's
        // answer. Neither capability imports the other.
        ForegroundNotificationFactory { ctx, content -> NotificationContentBuilder.build(ctx, content) },
    )

    /** app-foreground: publishes app.foreground-changed on every 0<->1 Activity-count transition. */
    @Provides
    @Singleton
    fun provideAppForegroundTracker(bus: EventBus, net: CoreRouter): AppForegroundTracker = AppForegroundTracker(bus, net)

    /**
     * boot-receiver: turns "the phone booted / the app was updated / the process started" into one system.restore-requested,
     * which alarm-ringer and task-wake (and any later feature) answer by rebuilding their own alarms.
     */
    @Provides
    @Singleton
    fun provideBootRestorer(
        @ApplicationContext context: Context,
        bus: EventBus,
        clock: Clock,
    ): BootRestorer = BootRestorer(context, bus, clock)

    /** alarm-ringer: diagnostic-only log on timer.expired / realtime-window.expired. */
    @Provides
    @Singleton
    fun provideTimerExpiryHandler(
        @ApplicationContext context: Context,
        bus: EventBus,
        clock: Clock,
    ): TimerExpiryHandler = TimerExpiryHandler(context, bus, clock)

    /**
     * task-wake: the scheduled-wake coordinator — arms wakes, decides preempt / wait / return,
     * and talks to everyone else only through the bus. Injected into its own receivers and
     * host activity; no other capability holds a reference to it.
     */
    @Provides
    @Singleton
    fun provideWakeCoordinator(
        @ApplicationContext context: Context,
        bus: EventBus,
        repository: TaskRepository,
        dao: TaskWakeDao,
        net: CoreRouter,
    ): WakeCoordinator = WakeCoordinator(context, bus, repository, dao, net)

    /**
     * timer-card: the card above the task list. Holds the stack of cards published on card.show and
     * which one is on screen; the activity's TimerCardView only observes it. Process-wide, so a card
     * published while no screen is open is waiting when one opens.
     */
    @Provides
    @Singleton
    fun provideTimerCardController(bus: EventBus): TimerCardController = TimerCardController(bus)

    // ── task-storage: database + DAOs ────────────────────────────────────────

    @Provides
    @Singleton
    fun provideTaskDatabase(
        @ApplicationContext context: Context,
    ): TaskDatabase = TaskDatabase.getDatabase(context)

    @Provides
    fun provideTaskDao(db: TaskDatabase): TaskDao = db.taskDao()

    @Provides
    fun provideRunLogDao(db: TaskDatabase): RunLogDao = db.runLogDao()

    @Provides
    fun provideInterruptReturnDao(db: TaskDatabase): InterruptReturnDao = db.interruptReturnDao()

    @Provides
    fun provideTaskLoadFactorDao(db: TaskDatabase): TaskLoadFactorDao = db.taskLoadFactorDao()

    @Provides
    fun provideTaskLinkDao(db: TaskDatabase): TaskLinkDao = db.taskLinkDao()

    @Provides
    fun provideTaskMembershipDao(db: TaskDatabase): TaskMembershipDao = db.taskMembershipDao()

    @Provides
    fun provideMembershipAclDao(db: TaskDatabase): MembershipAclDao = db.membershipAclDao()

    @Provides
    fun provideTaskWakeDao(db: TaskDatabase): TaskWakeDao = db.taskWakeDao()

    @Provides
    fun provideCallSwitchModeDao(db: TaskDatabase): CallSwitchModeDao = db.callSwitchModeDao()

    /** task-storage: serves the call switch's green / blue mode on the packet network. Built at process start. */
    @Provides
    @Singleton
    fun provideCallSwitchModeResponder(dao: CallSwitchModeDao, net: CoreRouter): CallSwitchModeResponder =
        CallSwitchModeResponder(dao, net)

    /** task-storage: saves every Start / Stop press. Built at process start. */
    @Provides
    @Singleton
    fun providePressResponder(@ApplicationContext context: Context, db: TaskDatabase, clock: Clock, bus: EventBus, net: CoreRouter): PressResponder =
        PressResponder(context, db, clock, bus, net)

    /** task-storage: serves one checked copy of the database for a backup. Built at process start. */
    @Provides
    @Singleton
    fun provideBackupCopyResponder(@ApplicationContext context: Context, net: CoreRouter): BackupCopyResponder =
        BackupCopyResponder(context, net)

    /** settings-storage: keeps the `setting` table and the settings files the same. Built at process start, before a setting can change. */
    @Provides
    @Singleton
    fun provideSettingKeeper(@ApplicationContext context: Context, clock: Clock, db: TaskDatabase, net: CoreRouter): SettingKeeper =
        SettingKeeper(context, clock, db.settingDao(), net)

    @Provides
    fun provideTaskForkDao(db: TaskDatabase): TaskForkDao = db.taskForkDao()

    // ── feature-toggles ──────────────────────────────────────────────────────

    @Provides
    @Singleton
    fun provideFeatureFlagStore(
        @ApplicationContext context: Context,
    ): SharedPrefsFeatureFlags = SharedPrefsFeatureFlags(context)

    @Provides
    @Singleton
    fun provideFeatureFlags(store: SharedPrefsFeatureFlags): FeatureFlags = store

    // ── Android system services ──────────────────────────────────────────────
    // Not owned by any capability: these are the OS's, and several capabilities
    // need them. Providing them here keeps every capability free of
    // `getSystemService` boilerplate and of each other.

    @Provides
    @Singleton
    fun provideAlarmManager(@ApplicationContext context: Context): AlarmManager =
        context.getSystemService()!!

    @Provides
    @Singleton
    fun provideNotificationManager(@ApplicationContext context: Context): NotificationManager =
        context.getSystemService()!!

    @Provides
    @Singleton
    fun provideUsageStatsManager(@ApplicationContext context: Context): UsageStatsManager =
        context.getSystemService()!!

    @Provides
    @Singleton
    fun provideVibrator(@ApplicationContext context: Context): Vibrator =
        context.getSystemService()!!

    @Provides
    @Singleton
    @AppPreferences
    fun provideAppPreferences(@ApplicationContext context: Context): SharedPreferences =
        context.getSharedPreferences("eevdf_prefs", Context.MODE_PRIVATE)
}
