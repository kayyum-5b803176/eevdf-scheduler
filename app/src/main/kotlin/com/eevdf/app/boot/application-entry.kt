package com.eevdf.app.boot

import android.app.Application
import com.eevdf.capabilities.alarmringer.AlarmCommandHandler
import com.eevdf.capabilities.alarmringer.TimerExpiryHandler
import com.eevdf.capabilities.accessibility.AccessibilityStatus
import com.eevdf.capabilities.adb.AdbEndpoints
import com.eevdf.capabilities.bluetooth.BluetoothConnections
import com.eevdf.capabilities.callautoswitch.OverlayCommandHandler
import com.eevdf.capabilities.settingsstorage.SettingKeeper
import com.eevdf.capabilities.shutdown.ShutdownEndpoints
import com.eevdf.capabilities.taskstorage.BackupCopyResponder
import com.eevdf.capabilities.taskstorage.CallSwitchModeResponder
import com.eevdf.capabilities.taskstorage.PressResponder
import com.eevdf.capabilities.featuretoggles.LogcatCrashReporter
import com.eevdf.capabilities.sound.SoundCueHandler
import com.eevdf.capabilities.vibration.VibrationCueHandler
import com.eevdf.capabilities.multidevicesync.SyncCoordinator
import com.eevdf.capabilities.foregroundservice.ForegroundServiceController
import com.eevdf.capabilities.tasklistscreen.TimerOwnerHost
import com.eevdf.capabilities.notification.NotificationCancelHandler
import com.eevdf.capabilities.notification.NotificationPostHandler
import com.eevdf.capabilities.appforeground.AppForegroundTracker
import com.eevdf.capabilities.bootreceiver.BootRestorer
import com.eevdf.capabilities.runhistory.TaskSavedCompactionHandler
import com.eevdf.capabilities.settingsstorage.contract.DisplayPrefs
import com.eevdf.capabilities.taskstorage.logic.BackupCheckpointHandler
import com.eevdf.capabilities.taskwake.WakeCoordinator
import com.eevdf.capabilities.timercard.TimerCardController
import com.eevdf.kernel.crashguard.CrashIsolation
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject

/**
 * Application entry point and Hilt composition root.
 *
 * `@HiltAndroidApp` triggers Hilt code generation, creating the
 * application-level dependency container that every `@AndroidEntryPoint`
 * (Activity / Service / Fragment / BroadcastReceiver) and `@HiltViewModel`
 * draws from. The bindings themselves live in `:composition`'s
 * `capability-bindings.kt` -- a separate module is fine for a Hilt @Module,
 * only the @HiltAndroidApp entry point below has the same-module restriction.
 *
 * Was `app/SchedulerApplication.kt`, then briefly lived at
 * `composition/boot/application-entry.kt` — moved back to `:app` because Hilt
 * requires the `@HiltAndroidApp` class to be compiled inside the actual
 * `com.android.application` module, not a library module composition depends
 * on. `composition/capability-bindings.kt` (a plain `@Module`, not the entry
 * point itself) has no such restriction and stays where it is.
 */
@HiltAndroidApp
class ApplicationEntry : Application() {

    /**
     * Requesting these at startup constructs each capability's bus subscriber,
     * which is what registers its subscriptions. They must exist before any
     * publisher can fire — see BackupCheckpointHandler's KDoc for why ordering
     * matters in the backup case specifically. The same ordering requirement
     * applies to [soundCueHandler]/[vibrationCueHandler]/[notificationCancelHandler]:
     * `Application.onCreate()` always runs before any `Service` (including
     * `AlarmForegroundService`, `alarm.ringing`'s publisher AND
     * `notification.cancel-requested`'s eventual publisher) is created in
     * this process, so listing them here guarantees they exist before the
     * first alarm can ever ring.
     *
     * This list, and `capability-bindings.kt`, are the only two places that
     * know which capabilities participate in the bus (rule 6).
     */
    @Inject lateinit var backupCheckpointHandler: BackupCheckpointHandler
    @Inject lateinit var backupCopyResponder: BackupCopyResponder   // serves task-storage/backup-copy.create
    @Inject lateinit var pressResponder: PressResponder             // serves task-storage/press.create
    @Inject lateinit var alarmCommandHandler: AlarmCommandHandler
    @Inject lateinit var callSwitchModeResponder: CallSwitchModeResponder   // serves task-storage/call-mode.read and .write on the packet network
    @Inject lateinit var accessibilityStatus: AccessibilityStatus   // answers accessibility.status-requested
    @Inject lateinit var overlayCommandHandler: OverlayCommandHandler
    @Inject lateinit var settingKeeper: SettingKeeper               // writes a changed setting to its table; before anything can change one
    @Inject lateinit var bluetoothConnections: BluetoothConnections     // serves bluetooth/…; before the sync, which asks it
    @Inject lateinit var adbEndpoints: AdbEndpoints                 // serves adb/…: messages to the other users of the phone
    @Inject lateinit var syncCoordinator: SyncCoordinator
    @Inject lateinit var shutdownEndpoints: ShutdownEndpoints       // serves shutdown/app.stop; while the app is down this class is not made
    @Inject lateinit var taskSavedCompactionHandler: TaskSavedCompactionHandler
    @Inject lateinit var soundCueHandler: SoundCueHandler
    @Inject lateinit var vibrationCueHandler: VibrationCueHandler
    @Inject lateinit var notificationCancelHandler: NotificationCancelHandler
    @Inject lateinit var notificationPostHandler: NotificationPostHandler
    @Inject lateinit var foregroundServiceController: ForegroundServiceController
    @Inject lateinit var timerExpiryHandler: TimerExpiryHandler
    @Inject lateinit var appForegroundTracker: AppForegroundTracker
    @Inject lateinit var timerCardController: TimerCardController   // hears card.show / card.hide from the first moment
    /**
     * The timer's one owner (task-list-screen). Created here so its answers to `scheduler.task-select-requested`,
     * `timer.start-requested`, `timer.pause-requested` and `timer.state-requested` are registered from the first moment of
     * the process — a phone call that wakes the app, or a bubble tap, then finds an answerer with no screen open. The owner
     * itself (the view model) is only built when a request or a screen first needs it.
     */
    @Inject lateinit var timerOwnerHost: TimerOwnerHost
    @Inject lateinit var wakeCoordinator: WakeCoordinator   // subscribes to current-task / foreground / wake-icon topics
    @Inject lateinit var bootRestorer: BootRestorer          // publishes system.restore-requested; its subscribers are the handlers above

    override fun onCreate() {
        super.onCreate()
        // Register the timer owner's bus answers before any receiver or service can publish a request.
        timerOwnerHost.start()
        // Apply before any Activity is drawn.
        DisplayPrefs.applyDarkMode(this)
        // Route crash-guard-contained failures to logcat. The kernel contains
        // them; this decides what to do with the report.
        CrashIsolation.install(LogcatCrashReporter)
        // Reports `screen.changed` — alarm-ringer (and any
        // future reader) consumes it via the bus, not this call.
        appForegroundTracker.install(this)
        // Last, after every handler above has subscribed: the process started, so put back what the system forgot
        // (alarms after a boot, an update or a force-stop). A no-op while "Restore alarms after reboot" is off.
        bootRestorer.install()
    }
}
