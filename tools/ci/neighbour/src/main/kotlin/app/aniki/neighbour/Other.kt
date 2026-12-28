package app.aniki.neighbour

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent

/** A second, empty accessibility service that can be switched on over the cable. */
class Other : AccessibilityService() {
    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit
    override fun onInterrupt() = Unit
}
