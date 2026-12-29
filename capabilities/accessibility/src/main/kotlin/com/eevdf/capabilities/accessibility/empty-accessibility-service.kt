package com.eevdf.capabilities.accessibility

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent

/** Stands in for [AppAccessibilityService] while the app is shut down (7.88.0): Android stays bound to it, and it does nothing. */
class EmptyAccessibilityService : AccessibilityService() {
    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit
    override fun onInterrupt() = Unit
}
