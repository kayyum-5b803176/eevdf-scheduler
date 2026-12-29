package com.eevdf.capabilities.sound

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
object SoundBindings {
    @Provides
    @IntoSet
    fun provideSoundManifest(): CapabilityManifest = SoundManifest

    @Provides
    @IntoSet
    fun provideSoundStart(handler: SoundCueHandler): CapabilityStart = handler

    @Provides
    @Singleton
    fun provideSoundCueHandler(@ApplicationContext context: Context, bus: EventBus, net: CoreRouter): SoundCueHandler = SoundCueHandler(context, bus, net)
}
