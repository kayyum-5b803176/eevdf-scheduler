package com.eevdf.capabilities.settingsscreens

import com.eevdf.kernel.eventbus.CapabilityManifest
import com.eevdf.kernel.eventbus.RequestTopic
import com.eevdf.kernel.eventbus.Topic
import com.eevdf.kernel.eventbus.Topics
import com.eevdf.kernel.network.Address

object SettingsScreensManifest : CapabilityManifest {
    override val capabilityId = "settings-screens"
    override val publishes: Set<Topic<*>> = setOf(
        Topics.VIBRATION_PREVIEW_REQUESTED,
    )
    override val subscribes: Set<Topic<*>> = emptySet()
    override val asks: Set<RequestTopic<*, *>> = setOf(
        Topics.ACCESSIBILITY_STATUS_REQUESTED,
    )
    // The test card of "event handle service" (7.84.0).
    override val calls: Set<Address> = setOf(
        Address("adb", "permission.check"),
        Address("adb", "users.check"),
        Address("shutdown", "app.stop"),   // the power icon (7.88.0)
    )

    override fun fallbackWhenUnavailable(topic: Topic<*>) {
        // No-op: settings-screens is UI over settings-storage. It reads and
        // writes preferences through that capability directly; it neither
        // publishes nor subscribes. If unavailable the user cannot open the
        // settings UI, but every already-saved preference still applies,
        // because the values live in settings-storage, not here.
    }
}
