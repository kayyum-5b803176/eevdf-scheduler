package com.eevdf.capabilities.timercard

import android.content.Context
import androidx.annotation.IdRes
import com.eevdf.capabilities.designsystem.output.FaceHost
import com.eevdf.capabilities.designsystem.output.TimerFaceBuilder
import com.eevdf.capabilities.designsystem.screens.Cards

/**
 * What the timer card file names, as this module's own resources: the view ids. The face builder lives in the design system and
 * cannot see this module's R, so it asks here. A name the card file uses that is missing below fails loudly the first time the
 * face is built (and CardSpecTest checks the lists agree).
 */
internal object TimerCardHost : FaceHost {

    private var shared: TimerFaceBuilder? = null

    /** The face builder, made from assets/cards/timer.card.yaml the first time a face is needed. */
    fun builder(context: Context): TimerFaceBuilder = shared ?: synchronized(this) {
        shared ?: TimerFaceBuilder(
            Cards.parse(context.applicationContext.assets.open(CARD_FILE).bufferedReader().use { it.readText() }),
            this,
        ).also { shared = it }
    }

    private const val CARD_FILE = "cards/timer.card.yaml"

    private val ids: Map<String, Int> = mapOf(
        "layoutTimerContent" to R.id.layoutTimerContent,
        "tvCurrentTaskName" to R.id.tvCurrentTaskName,
        "tvTimerPriority" to R.id.tvTimerPriority,
        "tvTimerDisplay" to R.id.tvTimerDisplay,
        "viewPhaseStatus" to R.id.viewPhaseStatus,
        "btnScheduleNext" to R.id.btnScheduleNext,
        "btnStartPause" to R.id.btnStartPause,
        "btnInt" to R.id.btnInt,
    )

    @IdRes override fun id(name: String): Int = ids[name] ?: error("the timer card file names a view '$name' that timer-card-host.kt does not know")
}
