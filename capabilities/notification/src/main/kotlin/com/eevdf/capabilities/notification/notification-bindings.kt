package com.eevdf.capabilities.notification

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

/** Hands this capability to the app: its manifest, and the part that is made at process start. No central list names it. */
@Module
@InstallIn(SingletonComponent::class)
object NotificationBindings {
    @Provides
    @IntoSet
    fun provideNotificationManifest(): CapabilityManifest = NotificationManifest

    @Provides
    @IntoSet
    fun provideNotificationStart(endpoints: NotificationEndpoints): CapabilityStart = endpoints

    @Provides
    @Singleton
    fun provideNotificationEndpoints(@ApplicationContext context: Context, net: CoreRouter): NotificationEndpoints = NotificationEndpoints(context, net)
}
