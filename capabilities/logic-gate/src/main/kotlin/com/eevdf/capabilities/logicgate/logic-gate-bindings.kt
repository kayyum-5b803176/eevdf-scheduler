package com.eevdf.capabilities.logicgate

import com.eevdf.kernel.eventbus.CapabilityManifest
import com.eevdf.kernel.eventbus.CapabilityStart
import com.eevdf.kernel.network.CoreRouter
import com.eevdf.kernel.network.SlotBoard
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet
import javax.inject.Singleton

/** Hands this capability to the app: its manifest, and the part that is made at process start. No other file names it. */
@Module
@InstallIn(SingletonComponent::class)
object LogicGateBindings {
    @Provides
    @IntoSet
    fun provideLogicGateManifest(): CapabilityManifest = LogicGateManifest

    @Provides
    @IntoSet
    fun provideLogicGateStart(start: LogicGateStart): CapabilityStart = start

    @Provides
    @Singleton
    fun provideGate(net: CoreRouter, board: SlotBoard): LogicGateStart = LogicGateStart(net, board)
}
