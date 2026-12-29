package com.eevdf.capabilities.bluetooth

import android.content.Context
import com.eevdf.kernel.eventbus.CapabilityManifest
import com.eevdf.kernel.eventbus.CapabilityStart
import com.eevdf.kernel.network.ConnectionSource
import com.eevdf.kernel.network.CoreRouter
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet
import javax.inject.Singleton

/** Hands this capability to the app: its manifest, the part that is made at process start, and the bytes of its connections. No other file names it. */
@Module
@InstallIn(SingletonComponent::class)
object BluetoothBindings {
    @Provides
    @IntoSet
    fun provideBluetoothManifest(): CapabilityManifest = BluetoothManifest

    @Provides
    @IntoSet
    fun provideBluetoothStart(connections: BluetoothConnections): CapabilityStart = connections

    @Provides
    @IntoSet
    fun provideBluetoothSource(connections: BluetoothConnections): ConnectionSource = connections

    @Provides
    @Singleton
    fun provideBluetoothConnections(@ApplicationContext context: Context, net: CoreRouter): BluetoothConnections = BluetoothConnections(context, net)
}
