package com.eevdf.capabilities.taskwake

import android.content.Context
import android.widget.EditText
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import com.eevdf.capabilities.designsystem.output.NumberBoxSpec
import com.eevdf.capabilities.designsystem.output.NumberGridBuilder
import com.eevdf.capabilities.designsystem.output.NumberGridSpec
import com.eevdf.capabilities.taskstorage.TaskWake

/**
 * The wake prompt: a mode row (Alarm | Timer) over a 2 × 3 grid of number-only boxes. What each
 * mode means is behind the ⓘ in the title, not printed in the popup. It opens in the mode this
 * task's wake was last set with.
 *
 *   Alarm  — Day Month Year / Hour Min Sec: the date and time it fires. Prefilled with a
 *            minute from now, or with the current alarm when one is armed.
 *   Timer  — the same boxes as a duration from now: "2 day 11 s" is Day 2, Sec 11.
 *
 * Fast entry: whenever one of the six boxes receives focus — a tap, the keyboard's Next / Enter moving
 * in, an arrow or D-pad move — its whole value is selected, so typing replaces it with no clearing
 * first. Hour, "3", Enter, "4", Enter, "0", Enter sets 3 h 4 m 0 s. Only the box that gained focus is
 * selected; tapping a box that already has focus just places the cursor (to fix one digit). The last
 * Enter, on Sec, closes the keyboard as it always has.
 *
 * Set validates (a real date in the future; a non-zero duration) and keeps the dialog open
 * with a message when it is not valid. Clear appears only when a wake is already armed.
 */
object WakePromptDialog {

    /**
     * Selects the whole text — but on the next loop turn, not now. Selecting right inside the focus
     * callback loses to the cursor placement a tap performs just after taking focus (the tap's touch-up
     * lands after the focus change and collapses the selection); posting lets the tap finish first, so
     * the selection is what the person is left with. Skipped if focus has moved on in the meantime.
     */
    private fun EditText.selectAllSoon() {
        post { if (isFocused) selectAll() }
    }

    fun show(
        context: Context,
        taskName: String,
        existing: TaskWake?,
        nowMs: Long = System.currentTimeMillis(),
        onSet: (mode: String, targetEpochMs: Long) -> Unit,
        onClear: (() -> Unit)?,
        onDismiss: () -> Unit = {},
    ) {
        // The dialog is drawn in code by the design system, so the look decides how the boxes, the switch and the surface are drawn.
        val form = NumberGridBuilder.build(context, NumberGridSpec(
            titleId = R.id.tvWakeTitle, infoId = R.id.wakeInfoIcon, groupId = R.id.wakeModeGroup,
            firstId = R.id.btnWakeModeAlarm, firstLabel = "Alarm", secondId = R.id.btnWakeModeTimer, secondLabel = "Timer",
            rows = listOf(
                listOf(NumberBoxSpec(R.id.etWakeDay, "Day", 5), NumberBoxSpec(R.id.etWakeMonth, "Month", 5), NumberBoxSpec(R.id.etWakeYear, "Year", 4)),
                listOf(NumberBoxSpec(R.id.etWakeHour, "Hour", 6), NumberBoxSpec(R.id.etWakeMinute, "Min", 7), NumberBoxSpec(R.id.etWakeSecond, "Sec", 9, last = true)),
            ),
        ))
        val group = form.group
        val day = form.boxes[0]; val month = form.boxes[1]; val year = form.boxes[2]
        val hour = form.boxes[3]; val minute = form.boxes[4]; val second = form.boxes[5]

        // Select-all on arrival, for each box on its own.
        val boxes = listOf(day, month, year, hour, minute, second)
        boxes.forEach { box ->
            // A look may already listen for focus (the underline field's accent line): keep that, then select.
            val drawn = box.onFocusChangeListener
            box.setOnFocusChangeListener { v, hasFocus ->
                drawn?.onFocusChange(v, hasFocus)
                if (hasFocus) (v as EditText).selectAllSoon()
            }
        }

        // Title row with the universal info icon; its text follows the selected mode.
        form.titleText.text = "Wake · $taskName"
        val info = form.info

        val armed = existing?.takeIf { it.isArmed }
        // Always the mode THIS task's wake was last set with (remembered per task, even after the wake
        // has fired or been cleared); Alarm for a task that never had one.
        var mode = WakeRules.initialMode(existing?.mode)

        fun setFields(f: WakeRules.Fields) {
            day.setText(f.day.toString());   month.setText(f.month.toString()); year.setText(f.year.toString())
            hour.setText(f.hour.toString()); minute.setText(f.minute.toString()); second.setText(f.second.toString())
        }

        fun fillFor(m: String) {
            if (m == TaskWake.MODE_ALARM) {
                info.infoText = WakeRules.modeInfo(m)
                // An armed alarm shows its own time; otherwise a minute from now, on the dot.
                val base = armed?.takeIf { it.mode == TaskWake.MODE_ALARM }?.targetEpochMs ?: (nowMs + 60_000L)
                setFields(WakeRules.fieldsOf(base).let { if (armed == null) it.copy(second = 0) else it })
            } else {
                info.infoText = WakeRules.modeInfo(m)
                setFields(WakeRules.Fields(0, 0, 0, 0, 0, 0))
            }
            // The boxes were just refilled: if one has focus, its new value is what the next digit should replace.
            boxes.firstOrNull { it.isFocused }?.selectAllSoon()
        }

        fun number(box: EditText): Int? = box.text?.toString().orEmpty().trim().let { if (it.isEmpty()) null else it.toIntOrNull() }

        group.check(if (mode == TaskWake.MODE_ALARM) R.id.btnWakeModeAlarm else R.id.btnWakeModeTimer)
        fillFor(mode)
        group.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (!isChecked) return@addOnButtonCheckedListener
            mode = if (checkedId == R.id.btnWakeModeAlarm) TaskWake.MODE_ALARM else TaskWake.MODE_TIMER
            fillFor(mode)
        }

        val builder = AlertDialog.Builder(context)
            .setCustomTitle(form.title)
            .setView(form.content)
            .setPositiveButton("Set", null)          // wired below, so an invalid entry does not close it
            .setNegativeButton("Cancel", null)
        if (onClear != null && armed != null) builder.setNeutralButton("Clear", null)
        val dialog = builder.create()
        NumberGridBuilder.paint(dialog)

        dialog.setOnDismissListener { onDismiss() }
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val now = System.currentTimeMillis()
                val target: Long?
                if (mode == TaskWake.MODE_ALARM) {
                    val d = number(day); val mo = number(month); val y = number(year)
                    val h = number(hour); val mi = number(minute); val s = number(second)
                    target = if (d == null || mo == null || y == null || h == null || mi == null || s == null) null
                             else WakeRules.alarmTarget(WakeRules.Fields(d, mo, y, h, mi, s), now)
                    if (target == null) { Toast.makeText(context, "Enter a real date and time in the future", Toast.LENGTH_SHORT).show(); return@setOnClickListener }
                } else {
                    val f = WakeRules.Fields(
                        number(day) ?: 0, number(month) ?: 0, number(year) ?: 0,
                        number(hour) ?: 0, number(minute) ?: 0, number(second) ?: 0,
                    )
                    target = WakeRules.timerTarget(f, now)
                    if (target == null) { Toast.makeText(context, "Enter how long from now", Toast.LENGTH_SHORT).show(); return@setOnClickListener }
                }
                val resolved: Long = target ?: return@setOnClickListener
                onSet(mode, resolved)
                dialog.dismiss()
            }
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL)?.setOnClickListener {
                onClear?.invoke()
                dialog.dismiss()
            }
        }
        dialog.show()
    }
}
