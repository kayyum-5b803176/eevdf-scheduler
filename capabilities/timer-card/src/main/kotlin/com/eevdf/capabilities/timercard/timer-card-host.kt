package com.eevdf.capabilities.timercard

import android.content.Context
import androidx.annotation.IdRes
import com.eevdf.capabilities.designsystem.output.FaceHost
import com.eevdf.capabilities.designsystem.output.TimerFaceBuilder
import com.eevdf.capabilities.designsystem.screens.Cards

/**
 * What the timer and alarm card files name, as this module's own resources: the view ids. The face builder lives in the design system and
 * cannot see this module's R, so it asks here. A name the card file uses that is missing below fails loudly the first time the
 * face is built (and CardSpecTest checks the lists agree).
 */
internal object TimerCardHost : FaceHost {

    private var timerBuilder: TimerFaceBuilder? = null
    private var alarmBuilder: TimerFaceBuilder? = null
    private var wakeBuilder: TimerFaceBuilder? = null

    /** The running-timer face builder, made from assets/cards/timer.card.yaml the first time a face is needed. */
    fun builder(context: Context): TimerFaceBuilder = timerBuilder ?: synchronized(this) {
        timerBuilder ?: TimerFaceBuilder(read(context, TIMER_FILE), this).also { timerBuilder = it }
    }

    /** The expired-timer face builder, from assets/cards/alarm.card.yaml; the face sits on the card's red. */
    fun alarm(context: Context): TimerFaceBuilder = alarmBuilder ?: synchronized(this) {
        alarmBuilder ?: TimerFaceBuilder(read(context, ALARM_FILE), this, onState = true).also { alarmBuilder = it }
    }

    /** The wake face builder, from assets/cards/wake.card.yaml; it too sits on the card's red. */
    fun wake(context: Context): TimerFaceBuilder = wakeBuilder ?: synchronized(this) {
        wakeBuilder ?: TimerFaceBuilder(read(context, WAKE_FILE), this, onState = true).also { wakeBuilder = it }
    }

    private fun read(context: Context, file: String) =
        Cards.parse(context.applicationContext.assets.open(file).bufferedReader().use { it.readText() })

    private const val TIMER_FILE = "cards/timer.card.yaml"
    private const val ALARM_FILE = "cards/alarm.card.yaml"
    private const val WAKE_FILE = "cards/wake.card.yaml"

    private val ids: Map<String, Int> = mapOf(
        "layoutTimerContent" to R.id.layoutTimerContent,
        "tvCurrentTaskName" to R.id.tvCurrentTaskName,
        "tvTimerPriority" to R.id.tvTimerPriority,
        "tvTimerDisplay" to R.id.tvTimerDisplay,
        "viewPhaseStatus" to R.id.viewPhaseStatus,
        "btnScheduleNext" to R.id.btnScheduleNext,
        "btnStartPause" to R.id.btnStartPause,
        "btnInt" to R.id.btnInt,
        "layoutAlarmContent" to R.id.layoutAlarmContent,
        "tvAlarmTaskName" to R.id.tvAlarmTaskName,
        "tvAlarmSubtitle" to R.id.tvAlarmSubtitle,
        "tvAlarmElapsed" to R.id.tvAlarmElapsed,
        "viewAlarmSpace" to R.id.viewAlarmSpace,
        "btnStopAlarm" to R.id.btnStopAlarm,
        "layoutWakeContent" to R.id.layoutWakeContent,
        "tvWakeTaskName" to R.id.tvWakeTaskName,
        "tvWakeSubtitle" to R.id.tvWakeSubtitle,
        "viewWakeSpace" to R.id.viewWakeSpace,
        "btnWakeDismiss" to R.id.btnWakeDismiss,
        "btnWakePrimary" to R.id.btnWakePrimary,
    )

    @IdRes override fun id(name: String): Int = ids[name] ?: error("the timer card file names a view '$name' that timer-card-host.kt does not know")
}
