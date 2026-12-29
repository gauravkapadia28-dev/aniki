package app.aniki.reader

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.view.accessibility.AccessibilityEvent

/**
 * What will read the screen. Android binds it once the owner has switched it on. So far it looks at nothing and keeps
 * nothing.
 */
class Eyes : AccessibilityService() {
    override fun onServiceConnected() {
        current = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() = Unit

    override fun onUnbind(intent: Intent?): Boolean {
        if (current === this) current = null
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        if (current === this) current = null
        super.onDestroy()
    }

    /** Does as Aniki has said. While nothing is read, there is nothing to do. */
    fun follow() = Unit

    companion object {
        /** The service that Android has bound, if it has. */
        @Volatile var current: Eyes? = null
            private set

        /** Has the service do as Aniki now says. Only Android can bind it, so there is nothing to ask for. */
        fun rouse() {
            current?.follow()
        }
    }
}
