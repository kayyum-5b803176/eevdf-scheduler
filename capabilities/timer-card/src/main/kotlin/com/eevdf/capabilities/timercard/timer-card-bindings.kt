package com.eevdf.capabilities.timercard

import com.eevdf.kernel.eventbus.CapabilityManifest
import com.eevdf.kernel.eventbus.CapabilityStart
import com.eevdf.kernel.eventbus.EventBus
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet
import javax.inject.Singleton

/** Hands this capability to the app: its manifest, and the part that is made at process start. No central list names it. */
@Module
@InstallIn(SingletonComponent::class)
object TimerCardBindings {
    @Provides
    @IntoSet
    fun provideTimerCardManifest(): CapabilityManifest = TimerCardManifest

    @Provides
    @IntoSet
    fun provideTimerCardStart(controller: TimerCardController): CapabilityStart = controller

    @Provides
    @Singleton
    fun provideTimerCardController(bus: EventBus): TimerCardController = TimerCardController(bus)
}
