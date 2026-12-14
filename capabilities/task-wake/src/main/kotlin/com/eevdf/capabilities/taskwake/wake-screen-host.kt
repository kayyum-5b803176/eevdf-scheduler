package com.eevdf.capabilities.taskwake

import android.content.Context
import android.widget.LinearLayout
import androidx.annotation.IdRes
import com.eevdf.capabilities.designsystem.output.AlertScreenBuilder
import com.eevdf.capabilities.designsystem.output.FaceHost
import com.eevdf.capabilities.designsystem.screens.Cards

/** What the wake alert's card file names, as this module's own view ids; the builder lives in the design system and cannot see them. */
internal object WakeScreenHost : FaceHost {

    /** The wake alert, built from assets/cards/wake-screen.card.yaml. */
    fun build(context: Context): LinearLayout = AlertScreenBuilder(
        Cards.parse(context.applicationContext.assets.open("cards/wake-screen.card.yaml").bufferedReader().use { it.readText() }),
        this,
    ).build(context)

    private val ids: Map<String, Int> = mapOf(
        "wakeAlertRoot" to R.id.wakeAlertRoot,
        "tvWakeAlertTitle" to R.id.tvWakeAlertTitle,
        "tvWakeAlertSubtitle" to R.id.tvWakeAlertSubtitle,
        "btnWakeAlertDismiss" to R.id.btnWakeAlertDismiss,
        "btnWakeAlertPause" to R.id.btnWakeAlertPause,
    )

    @IdRes override fun id(name: String): Int = ids[name] ?: error("the wake alert file names a view '$name' that wake-screen-host.kt does not know")
}
