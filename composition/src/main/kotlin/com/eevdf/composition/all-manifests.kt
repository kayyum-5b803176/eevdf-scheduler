package com.eevdf.composition

import com.eevdf.capabilities.accessibility.AccessibilityManifest
import com.eevdf.capabilities.adb.AdbManifest
import com.eevdf.capabilities.addtaskscreen.AddTaskScreenManifest
import com.eevdf.capabilities.alarmringer.AlarmRingerManifest
import com.eevdf.capabilities.appforeground.AppForegroundManifest
import com.eevdf.capabilities.backuprestore.BackupRestoreManifest
import com.eevdf.capabilities.bluetooth.BluetoothManifest
import com.eevdf.capabilities.bootreceiver.BootReceiverManifest
import com.eevdf.capabilities.callautoswitch.CallAutoswitchManifest
import com.eevdf.capabilities.countdowntimer.CountdownTimerManifest
import com.eevdf.capabilities.designsystem.DesignSystemManifest
import com.eevdf.capabilities.buslog.BusLogManifest
import com.eevdf.capabilities.featuretoggles.FeatureTogglesManifest
import com.eevdf.capabilities.filemanager.FileManagerManifest
import com.eevdf.capabilities.foregroundservice.ForegroundServiceManifest
import com.eevdf.capabilities.forkscreen.ForkScreenManifest
import com.eevdf.capabilities.grouppicker.GroupPickerManifest
import com.eevdf.capabilities.linksscreen.LinksScreenManifest
import com.eevdf.capabilities.multidevicesync.MultiDeviceSyncManifest
import com.eevdf.capabilities.navigationroutes.NavigationRoutesManifest
import com.eevdf.capabilities.notification.NotificationManifest
import com.eevdf.capabilities.permissions.PermissionsManifest
import com.eevdf.capabilities.runhistory.RunHistoryManifest
import com.eevdf.capabilities.settingsscreens.SettingsScreensManifest
import com.eevdf.capabilities.settingsstorage.SettingsStorageManifest
import com.eevdf.capabilities.shutdown.ShutdownManifest
import com.eevdf.capabilities.sound.SoundManifest
import com.eevdf.capabilities.statsscreens.StatsScreensManifest
import com.eevdf.capabilities.tasklistscreen.TaskListScreenManifest
import com.eevdf.capabilities.taskscheduling.TaskSchedulingManifest
import com.eevdf.capabilities.taskstorage.TaskStorageManifest
import com.eevdf.capabilities.taskwake.TaskWakeManifest
import com.eevdf.capabilities.timelinescreen.TimelineScreenManifest
import com.eevdf.capabilities.timercard.TimerCardManifest
import com.eevdf.capabilities.vibration.VibrationManifest
import com.eevdf.kernel.eventbus.CapabilityManifest

/**
 * Every capability's manifest, in one list (7.30.0). The composition layer is the one place allowed to know the full list of
 * capabilities (rule 6), so it hands the list to the bus once, at start-up; the bus-log screen's Rules tab reads it back.
 * Adding capability N+1 adds one line here. A manifest that is missing from this list shows up on the Rules tab as undeclared.
 */
object AllManifests {
    val all: List<CapabilityManifest> = listOf(
        AccessibilityManifest,
        AdbManifest,
        AddTaskScreenManifest,
        AlarmRingerManifest,
        AppForegroundManifest,
        BackupRestoreManifest,
        BluetoothManifest,
        BootReceiverManifest,
        CallAutoswitchManifest,
        CountdownTimerManifest,
        DesignSystemManifest,
        BusLogManifest,
        FeatureTogglesManifest,
        FileManagerManifest,
        ForegroundServiceManifest,
        ForkScreenManifest,
        GroupPickerManifest,
        LinksScreenManifest,
        MultiDeviceSyncManifest,
        NavigationRoutesManifest,
        NotificationManifest,
        PermissionsManifest,
        RunHistoryManifest,
        SettingsScreensManifest,
        SettingsStorageManifest,
        ShutdownManifest,
        SoundManifest,
        StatsScreensManifest,
        TaskListScreenManifest,
        TaskSchedulingManifest,
        TaskStorageManifest,
        TaskWakeManifest,
        TimelineScreenManifest,
        TimerCardManifest,
        VibrationManifest,
    )
}
