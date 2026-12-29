package com.eevdf.capabilities.shutdown

import android.content.Context
import com.eevdf.kernel.clock.Clock
import com.eevdf.kernel.eventbus.CapabilityManifest
import com.eevdf.kernel.eventbus.CapabilityStart
import com.eevdf.kernel.network.CoreRouter
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet
import javax.inject.Singleton

/** Hands this capability to the app: its manifest, and the part that is made at process start. No other file names it. */
@Module
@InstallIn(SingletonComponent::class)
object ShutdownBindings {
    @Provides
    @IntoSet
    fun provideShutdownManifest(): CapabilityManifest = ShutdownManifest

    @Provides
    @IntoSet
    fun provideShutdownStart(endpoints: ShutdownEndpoints): CapabilityStart = endpoints

    @Provides
    @Singleton
    fun provideShutdownEndpoints(@ApplicationContext context: Context, net: CoreRouter, clock: Clock): ShutdownEndpoints = ShutdownEndpoints(context, net, clock)
}
