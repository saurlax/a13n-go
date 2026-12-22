package com.saurlax.a13ngo.mobile

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent

class MobileService : AccessibilityService() {
    companion object {
        var current: MobileService? = null
            private set
    }

    var session: MobileModule? = null

    override fun onServiceConnected() {
        // Some apps replace their page without a window change event.
        if (android.os.Build.VERSION.SDK_INT >= 33) setCacheEnabled(false)
        current = this
    }

    override fun onUnbind(intent: android.content.Intent): Boolean {
        session?.close()
        if (current === this) current = null
        return super.onUnbind(intent)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) = Unit
    override fun onInterrupt() { session?.close() }
    override fun onDestroy() {
        session?.close()
        if (current === this) current = null
        super.onDestroy()
    }
}
