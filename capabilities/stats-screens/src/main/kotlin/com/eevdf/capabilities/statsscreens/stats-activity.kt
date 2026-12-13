package com.eevdf.capabilities.statsscreens

import androidx.lifecycle.lifecycleScope
import com.eevdf.capabilities.designsystem.screens.ScreenActivity
import com.eevdf.capabilities.designsystem.screens.ScreenHandle
import com.eevdf.capabilities.runhistory.RunLogDao
import com.eevdf.capabilities.taskstorage.TaskDao
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

/**
 * Task statistics. The page is `assets/screens/stats.screen.yaml` (three tabs of cards); each tab's class loads its numbers and
 * fills the cards. Nothing here builds a view.
 */
@AndroidEntryPoint
class StatsActivity : ScreenActivity() {

    @Inject lateinit var taskDao: TaskDao
    @Inject lateinit var runLogDao: RunLogDao
    @Inject lateinit var clock: com.eevdf.kernel.clock.Clock

    override val screenName = "stats"

    override fun onScreen(screen: ScreenHandle) {
        StatsOverviewTab(this, lifecycleScope, screen, taskDao, runLogDao, clock)
        StatsChartsTab(this, lifecycleScope, screen, taskDao, runLogDao, clock)
        StatsCalendarTab(this, lifecycleScope, screen, taskDao, runLogDao, clock)
    }
}
