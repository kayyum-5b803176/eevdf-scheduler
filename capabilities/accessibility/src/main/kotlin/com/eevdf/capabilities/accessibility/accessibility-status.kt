package com.eevdf.capabilities.accessibility

import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Context
import android.view.accessibility.AccessibilityManager
import com.eevdf.kernel.eventbus.CapabilityStart
import com.eevdf.kernel.eventbus.EventBus
import com.eevdf.kernel.eventbus.Topics

/**
 * Answers `accessibility.status-requested`: is the app's accessibility service switched on in Android's settings?
 *
 * Built when the process starts (like the other handlers), so the answer is there before any screen asks. It reads the
 * system's own list of enabled services, which needs no permission. "Enabled" is what the user controls; Android connects
 * the service on its own schedule, so a just-enabled service may take a moment to run.
 */
class AccessibilityStatus(
    private val context: Context,
    bus: EventBus,
) : CapabilityStart {
    init {
        bus.respondTo(Topics.ACCESSIBILITY_STATUS_REQUESTED, CAPABILITY_ID) { _ -> isEnabled(context) }
    }

    companion object {
        private const val CAPABILITY_ID = "accessibility"

        fun isEnabled(context: Context): Boolean {
            val manager = context.getSystemService(AccessibilityManager::class.java) ?: return false
            return manager.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK).any {
                val service = it.resolveInfo.serviceInfo
                service.packageName == context.packageName && service.name == AppAccessibilityService::class.java.name
            }
        }
    }
}
