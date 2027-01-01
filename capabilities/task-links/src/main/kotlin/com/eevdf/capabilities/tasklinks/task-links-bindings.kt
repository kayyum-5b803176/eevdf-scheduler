package com.eevdf.capabilities.tasklinks

import com.eevdf.kernel.eventbus.CapabilityManifest
import com.eevdf.kernel.eventbus.CapabilityStart
import com.eevdf.kernel.network.CoreRouter
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet
import javax.inject.Singleton

/** Hands this capability to the app: its manifest, and the part that is made at process start. No other file names it. */
@Module
@InstallIn(SingletonComponent::class)
object TaskLinksBindings {
    @Provides
    @IntoSet
    fun provideTaskLinksManifest(): CapabilityManifest = TaskLinksManifest

    @Provides
    @IntoSet
    fun provideTaskLinksStart(start: LinksStart): CapabilityStart = start

    @Provides
    @Singleton
    fun provideLinksStart(net: CoreRouter): LinksStart = LinksStart(net)
}
