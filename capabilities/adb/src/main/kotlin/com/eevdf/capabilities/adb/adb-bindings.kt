package com.eevdf.capabilities.adb

import android.content.Context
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
object AdbBindings {
    @Provides
    @IntoSet
    fun provideAdbManifest(): CapabilityManifest = AdbManifest

    @Provides
    @IntoSet
    fun provideAdbStart(endpoints: AdbEndpoints): CapabilityStart = endpoints

    @Provides
    @Singleton
    fun provideAdbEndpoints(@ApplicationContext context: Context, net: CoreRouter): AdbEndpoints = AdbEndpoints(context, net)
}
