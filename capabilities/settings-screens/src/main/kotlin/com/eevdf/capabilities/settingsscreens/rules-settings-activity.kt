package com.eevdf.capabilities.settingsscreens

import android.os.Bundle
import android.view.MenuItem
import android.widget.LinearLayout
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.Toolbar
import com.eevdf.capabilities.designsystem.entities.SkeletonCardEntity
import com.eevdf.capabilities.designsystem.entities.SkeletonSmallInput
import com.eevdf.capabilities.designsystem.output.SkeletonCardView
import com.eevdf.capabilities.designsystem.renderers.renderSkeletonCard
import com.eevdf.capabilities.settingsstorage.state.WakePrefs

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
 * Each row is the skeleton toggle-shaped card; its description sits behind the info icon in the title row
 * and opens as a bottom sheet for that row only. Only the preferences live here ([WakePrefs]); `task-wake`
 * reads them and hears them change. Nothing in this screen knows how a wake works.
 */
class RulesSettingsActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_rules_settings)

        setSupportActionBar(findViewById<Toolbar>(R.id.rulesToolbar))
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        supportActionBar?.title = "rules"

        val content = findViewById<LinearLayout>(R.id.rulesContent)

        addToggle(
            content, "DL wake",
            info = "a deadline task that wakes by itself (sleep ends, a new period starts, a slot frees) asks to " +
                "preempt the current task, even with the app closed.",
            checked = WakePrefs.isClassWakeEnabled(this, DEADLINE),
            onChange = { WakePrefs.setClassWakeEnabled(this, DEADLINE, it) },
        )
        addToggle(
            content, "RT wake",
            info = "a realtime task asks to preempt when its window opens, its sleep ends or a slot frees, even " +
                "with the app closed.",
            checked = WakePrefs.isClassWakeEnabled(this, REALTIME),
            onChange = { WakePrefs.setClassWakeEnabled(this, REALTIME, it) },
        )
        addToggle(
            content, "DL end alert",
            info = "when the runtime budget of a deadline task is used up while it, or a task inside it, is running, " +
                "a card asks to Dismiss or Pause.\n\n" +
                "it never appears when nothing of that task is running.",
            checked = WakePrefs.isClassEndAlertEnabled(this, DEADLINE),
            onChange = { WakePrefs.setClassEndAlertEnabled(this, DEADLINE, it) },
        )
        addToggle(
            content, "RT end alert",
            info = "when the window of a realtime task closes while it, or a task inside it, is running, " +
                "a card asks to Dismiss or Pause.\n\n" +
                "it never appears when nothing of that task is running.",
            checked = WakePrefs.isClassEndAlertEnabled(this, REALTIME),
            onChange = { WakePrefs.setClassEndAlertEnabled(this, REALTIME, it) },
        )
        addToggle(
            content, "linux preemption rule",
            info = "for alarm and timer wakes.\n\n" +
                "when on, an RT wake needs a strictly higher priority (equal does not preempt) and a DL wake " +
                "needs an earlier deadline, as in linux.\n\n" +
                "when off, an equal priority may preempt, as before.",
            checked = WakePrefs.isLinuxWakeRuleEnabled(this),
            onChange = { WakePrefs.setLinuxWakeRuleEnabled(this, it) },
        )
    }

    /** One skeleton toggle-shaped row: title, state line, switch, and the description behind the info icon. */
    private fun addToggle(
        container: LinearLayout, title: String, info: String, checked: Boolean, onChange: (Boolean) -> Unit,
    ) {
        lateinit var card: SkeletonCardView
        // The switch is rebuilt with the new state each time it flips, like the template's own demo card, so what
        // the real switch shows and what the state line says never drift apart.
        fun toggle(isChecked: Boolean): SkeletonSmallInput.Toggle = SkeletonSmallInput.Toggle(
            checked = isChecked,
            onChange = { now ->
                onChange(now)
                card.metric = stateText(now)
                card.smallInputs = listOf(toggle(now))
            },
        )
        card = renderSkeletonCard(this, SkeletonCardEntity(
            title = title,
            metric = stateText(checked),
            smallInputs = listOf(toggle(checked)),
            info = info,
        ))
        container.addView(card)
    }

    private fun stateText(on: Boolean) = if (on) "enabled" else "disabled"

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (item.itemId == android.R.id.home) { finish(); return true }
        return super.onOptionsItemSelected(item)
    }

    private companion object {
        const val DEADLINE = "dl_sched_class"
        const val REALTIME = "rt_sched_class"
    }
}
