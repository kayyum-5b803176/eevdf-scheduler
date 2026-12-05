package com.eevdf.capabilities.settingsscreens

import com.eevdf.kernel.eventbus.CapabilityManifest
import com.eevdf.kernel.eventbus.Topic
import com.eevdf.kernel.eventbus.Topics

object SettingsScreensManifest : CapabilityManifest {
    override val capabilityId = "settings-screens"
    // Event handle service page: the Cross-user cards switch is asked of user-link over the bus.
    override val publishes: Set<Topic<*>> = setOf(Topics.USER_LINK_ENABLE_REQUESTED)
    override val subscribes: Set<Topic<*>> = emptySet()

    override fun fallbackWhenUnavailable(topic: Topic<*>) {
        // No-op: settings-screens is UI over settings-storage. It reads and
        // writes preferences through that capability directly; it neither
        // publishes nor subscribes. If unavailable the user cannot open the
        // settings UI, but every already-saved preference still applies,
        // because the values live in settings-storage, not here.
    }
}
