package com.eevdf.capabilities.runhistory

import com.eevdf.kernel.eventbus.CapabilityManifest
import com.eevdf.kernel.eventbus.CapabilityStart
import com.eevdf.kernel.network.CoreRouter
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet
import javax.inject.Singleton

/** Hands this capability to the app: its manifest, and the part that is made at process start. No central list names it. */
@Module
@InstallIn(SingletonComponent::class)
object RunHistoryBindings {
    @Provides
    @IntoSet
    fun provideRunHistoryManifest(): CapabilityManifest = RunHistoryManifest

    @Provides
    @IntoSet
    fun provideRunHistoryStart(handler: TaskSavedCompactionHandler): CapabilityStart = handler

    @Provides
    @Singleton
    fun provideTaskSavedCompactionHandler(runLog: RunLogRepository, net: CoreRouter): TaskSavedCompactionHandler = TaskSavedCompactionHandler(runLog, net)
}
