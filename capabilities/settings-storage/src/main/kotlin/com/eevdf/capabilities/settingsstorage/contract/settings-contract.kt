package com.eevdf.capabilities.settingsstorage.contract

import com.eevdf.capabilities.settingsstorage.state.AutoSwitchPrefs as AutoSwitchState
import com.eevdf.capabilities.settingsstorage.state.DisplayPrefs as DisplayState
import com.eevdf.capabilities.settingsstorage.state.ForegroundUserPrefs as ForegroundUserState
import com.eevdf.capabilities.settingsstorage.state.HardwareKeyPrefs as HardwareKeyState
import com.eevdf.capabilities.settingsstorage.state.HoistPrefs as HoistState
import com.eevdf.capabilities.settingsstorage.state.OverQuotaPrefs as OverQuotaState
import com.eevdf.capabilities.settingsstorage.state.NotificationPrefs as NotificationState
import com.eevdf.capabilities.settingsstorage.state.QuickActionPrefs as QuickActionState
import com.eevdf.capabilities.settingsstorage.state.SoundPrefs as SoundState
import com.eevdf.capabilities.settingsstorage.state.VibrationPrefs as VibrationState
import com.eevdf.capabilities.settingsstorage.state.WakePrefs as WakeState

/**
 * THE settings contract: the only package other capabilities may import from `settings-storage`.
 *
 * Each name below is the stable address of one preference group. Where the group is stored, and under which
 * keys, is private to `settings-storage` (`settingsstorage.state`); the architecture guard (rule 12) fails the
 * build script when anything outside the capability imports that package. So the storage behind a name can be
 * moved, split or replaced (for example behind a bus topic) without touching a single caller.
 *
 * This first step keeps every member callers already use unchanged. Narrowing each group to a read-only
 * interface for readers is the next step, and it only has to happen here.
 *
 * `AppPreferences` (the Hilt qualifier annotation) lives in this package too, as a real class, since Hilt reads the
 * annotation type itself and a typealias cannot stand in for it.
 */
typealias AutoSwitchPrefs = AutoSwitchState
typealias DisplayPrefs = DisplayState
typealias ForegroundUserPrefs = ForegroundUserState
typealias HardwareKeyPrefs = HardwareKeyState
typealias HoistPrefs = HoistState
typealias OverQuotaPrefs = OverQuotaState
typealias NotificationPrefs = NotificationState
typealias QuickActionPrefs = QuickActionState
typealias SoundPrefs = SoundState
typealias VibrationPrefs = VibrationState
typealias WakePrefs = WakeState
