package com.eevdf.capabilities.alarmringer

import android.content.Context
import android.widget.LinearLayout
import androidx.annotation.IdRes
import com.eevdf.capabilities.designsystem.output.AlertScreenBuilder
import com.eevdf.capabilities.designsystem.output.FaceHost
import com.eevdf.capabilities.designsystem.screens.Cards

/** What the alarm screen's card file names, as this module's own view ids; the builder lives in the design system and cannot see them. */
internal object AlarmScreenHost : FaceHost {

    /** The full-screen alarm, built from assets/cards/alarm-screen.card.yaml. */
    fun build(context: Context): LinearLayout = AlertScreenBuilder(
        Cards.parse(context.applicationContext.assets.open("cards/alarm-screen.card.yaml").bufferedReader().use { it.readText() }),
        this,
    ).build(context)

    private val ids: Map<String, Int> = mapOf(
        "alarmScreenRoot" to R.id.alarmScreenRoot,
        "tvAlarmActivityKicker" to R.id.tvAlarmActivityKicker,
        "tvAlarmActivityTaskName" to R.id.tvAlarmActivityTaskName,
        "tvAlarmActivityElapsed" to R.id.tvAlarmActivityElapsed,
        "tvAlarmActivityCaption" to R.id.tvAlarmActivityCaption,
        "btnAlarmActivityStop" to R.id.btnAlarmActivityStop,
    )

    @IdRes override fun id(name: String): Int = ids[name] ?: error("the alarm screen file names a view '$name' that alarm-screen-host.kt does not know")
}
