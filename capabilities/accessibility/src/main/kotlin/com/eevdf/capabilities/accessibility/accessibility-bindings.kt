package com.eevdf.capabilities.accessibility

import android.content.Context
import com.eevdf.kernel.eventbus.CapabilityManifest
import com.eevdf.kernel.eventbus.CapabilityStart
import com.eevdf.kernel.eventbus.EventBus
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
object AccessibilityBindings {
    @Provides
    @IntoSet
    fun provideAccessibilityManifest(): CapabilityManifest = AccessibilityManifest

    @Provides
    @IntoSet
    fun provideAccessibilityStart(status: AccessibilityStatus): CapabilityStart = status

    @Provides
    @Singleton
    fun provideAccessibilityStatus(@ApplicationContext context: Context, bus: EventBus): AccessibilityStatus = AccessibilityStatus(context, bus)
}
