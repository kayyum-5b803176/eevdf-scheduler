package com.eevdf.capabilities.settingsscreens

import com.eevdf.capabilities.designsystem.screens.ScreenActivity
import com.eevdf.capabilities.designsystem.screens.ScreenHandle
import com.eevdf.capabilities.settingsstorage.contract.WakePrefs

/**
 * Settings → core → rules: how a wake decides whether it may preempt the current task (`task-wake`).
 *
 *   • DL wake  — a deadline task that becomes runnable by itself may ask to preempt. ON by default.
 *   • RT wake  — the same for a realtime task. ON by default.
 *   • DL end alert / RT end alert — when a deadline task's runtime budget is used up, or a realtime task's window closes,
 *     WHILE that task (or a task inside it) is running, a card asks to Dismiss or Pause. Never shown when nothing of it
 *     runs. ON by default.
 *   • linux preemption rule — for alarm and timer wakes: inside a class, realtime needs a strictly higher
 *     priority and deadline an earlier deadline. OFF by default (an equal priority may preempt, as before).
 *
 * The rows and their explanations are in `assets/screens/rules.screen.yaml`. Only the preferences live here
 * ([WakePrefs]); `task-wake` reads them and hears them change. Nothing in this screen knows how a wake works.
 */
class RulesSettingsActivity : ScreenActivity() {

    override val screenName = "rules"

    override fun onScreen(screen: ScreenHandle) {
        screen.toggle("dl-wake").bind({ WakePrefs.isClassWakeEnabled(this, DEADLINE) }) { WakePrefs.setClassWakeEnabled(this, DEADLINE, it) }
        screen.toggle("rt-wake").bind({ WakePrefs.isClassWakeEnabled(this, REALTIME) }) { WakePrefs.setClassWakeEnabled(this, REALTIME, it) }
        screen.toggle("dl-end-alert").bind({ WakePrefs.isClassEndAlertEnabled(this, DEADLINE) }) { WakePrefs.setClassEndAlertEnabled(this, DEADLINE, it) }
        screen.toggle("rt-end-alert").bind({ WakePrefs.isClassEndAlertEnabled(this, REALTIME) }) { WakePrefs.setClassEndAlertEnabled(this, REALTIME, it) }
        screen.toggle("linux-rule").bind({ WakePrefs.isLinuxWakeRuleEnabled(this) }) { WakePrefs.setLinuxWakeRuleEnabled(this, it) }
    }

    private companion object {
        const val DEADLINE = "dl_sched_class"
        const val REALTIME = "rt_sched_class"
    }
}
