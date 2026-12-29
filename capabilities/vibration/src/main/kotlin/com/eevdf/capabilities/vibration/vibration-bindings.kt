package com.eevdf.capabilities.vibration

import android.content.Context
import com.eevdf.kernel.eventbus.CapabilityManifest
import com.eevdf.kernel.eventbus.CapabilityStart
import com.eevdf.kernel.eventbus.EventBus
import com.eevdf.kernel.network.CoreRouter
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet
import javax.inject.Singleton

/** Hands this capability to the app: its manifest, and the part that is made at process start. No central list names it. */
@Module
@InstallIn(SingletonComponent::class)
object VibrationBindings {
    @Provides
    @IntoSet
    fun provideVibrationManifest(): CapabilityManifest = VibrationManifest

    @Provides
    @IntoSet
    fun provideVibrationStart(handler: VibrationCueHandler): CapabilityStart = handler

    @Provides
    @Singleton
    fun provideVibrationCueHandler(@ApplicationContext context: Context, bus: EventBus, net: CoreRouter): VibrationCueHandler = VibrationCueHandler(context, bus, net)
}
