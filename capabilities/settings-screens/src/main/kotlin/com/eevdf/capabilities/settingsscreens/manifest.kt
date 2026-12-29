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
    override val slots: Map<String, String> = mapOf(
        "settings.toolbar" to "a button in the toolbar of Settings, with an icon, that has to be held for 3 seconds; a tap shows its label",
        "settings.menu" to "an entry of the overflow menu of Settings",
        "settings.page" to "a row in Settings, tab app, with a second line; for the settings page of a capability",
    )

    override val calls: Set<Address> = setOf(
        Address("adb", "permission.check"),
        Address("adb", "speed-test.start"),
    )

    override fun fallbackWhenUnavailable(topic: Topic<*>) {
        // No-op: settings-screens is UI over settings-storage. It reads and
        // writes preferences through that capability directly; it neither
        // publishes nor subscribes. If unavailable the user cannot open the
        // settings UI, but every already-saved preference still applies,
        // because the values live in settings-storage, not here.
    }
}
