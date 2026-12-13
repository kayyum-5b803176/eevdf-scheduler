package com.eevdf.capabilities.tasklistscreen.output

import android.content.Context
import androidx.annotation.DrawableRes
import androidx.annotation.IdRes
import com.eevdf.capabilities.designsystem.output.CardHost
import com.eevdf.capabilities.designsystem.output.TaskCardBuilder
import com.eevdf.capabilities.designsystem.screens.Cards
import com.eevdf.capabilities.tasklistscreen.R

/**
 * What the task card file names, as this module's own resources: the view ids, the three pill shapes and the eight icons.
 * The card builder lives in the design system and cannot see this module's R, so it asks here. A name the card file uses
 * that is missing below fails loudly the first time the card is built (and CardSpecTest checks the lists agree).
 */
internal object TaskCardHost : CardHost {

    private var shared: TaskCardBuilder? = null

    /** The card builder, made from assets/cards/task.card.yaml the first time a card is needed. A file that breaks the card vocabulary stops here with every problem listed. */
    fun builder(context: Context): TaskCardBuilder = shared ?: synchronized(this) {
        shared ?: TaskCardBuilder(
            Cards.parse(context.applicationContext.assets.open(CARD_FILE).bufferedReader().use { it.readText() }),
            this,
        ).also { shared = it }
    }

    private const val CARD_FILE = "cards/task.card.yaml"

    private val ids: Map<String, Int> = mapOf(
        "cardTask" to R.id.cardTask,
        "viewRunningIndicator" to R.id.viewRunningIndicator,
        "layoutCardContent" to R.id.layoutCardContent,
        "tvRank" to R.id.tvRank,
        "tvTaskName" to R.id.tvTaskName,
        "tvCategory" to R.id.tvCategory,
        "tvLinkBadge" to R.id.tvLinkBadge,
        "tvPriority" to R.id.tvPriority,
        "tvDlStatus" to R.id.tvDlStatus,
        "tvRtStatus" to R.id.tvRtStatus,
        "tvQuotaRemaining" to R.id.tvQuotaRemaining,
        "progressTask" to R.id.progressTask,
        "progressNotice" to R.id.progressNotice,
        "progressQuota" to R.id.progressQuota,
        "rowTimeInfo" to R.id.rowTimeInfo,
        "tvTimeSlice" to R.id.tvTimeSlice,
        "tvRemaining" to R.id.tvRemaining,
        "rowEevdfMetrics" to R.id.rowEevdfMetrics,
        "tvVruntime" to R.id.tvVruntime,
        "tvVdeadline" to R.id.tvVdeadline,
        "tvCpuShare" to R.id.tvCpuShare,
        "tvRunCount" to R.id.tvRunCount,
        "rowActionButtons" to R.id.rowActionButtons,
        "btnSleep" to R.id.btnSleep,
        "btnWake" to R.id.btnWake,
        "btnRevert" to R.id.btnRevert,
        "btnResetSlice" to R.id.btnResetSlice,
        "btnGroupToggle" to R.id.btnGroupToggle,
        "btnRun" to R.id.btnRun,
        "btnComplete" to R.id.btnComplete,
        "btnDelete" to R.id.btnDelete,
    )

    private val shapes: Map<String, Int> = mapOf(
        "pill-dl" to R.drawable.bg_dl_badge,
        "pill-rt" to R.drawable.bg_rt_badge,
        "pill-link" to R.drawable.bg_link_badge,
    )

    private val icons: Map<String, Int> = mapOf(
        "sleep" to R.drawable.ic_moon_24,
        "wake" to R.drawable.ic_wake_24,
        "revert" to R.drawable.ic_undo_24,
        "reset" to R.drawable.outline_rotate_left_24,
        "toggle" to R.drawable.outline_arrow_circle_down_24,
        "run" to R.drawable.outline_timer_play_24,
        "complete" to R.drawable.outline_check_circle_24,
        "delete" to R.drawable.baseline_delete_24,
    )

    @IdRes override fun id(name: String): Int = ids[name] ?: error("the task card file names a view '$name' that task-card-host.kt does not know")
    @DrawableRes override fun shape(role: String): Int = shapes[role] ?: error("no shape for the pill '$role' in task-card-host.kt")
    @DrawableRes override fun icon(name: String): Int = icons[name] ?: error("no icon '$name' in task-card-host.kt")
}
