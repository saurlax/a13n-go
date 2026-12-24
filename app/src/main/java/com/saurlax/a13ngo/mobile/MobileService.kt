package com.saurlax.a13ngo.mobile

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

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

    // Prefetch only while building a single observation. Input validation must read live nodes.
    fun <T> observeRoot(controls: Boolean, read: (AccessibilityNodeInfo?) -> T): T {
        if (!controls || android.os.Build.VERSION.SDK_INT < 33) return read(rootInActiveWindow)
        setCacheEnabled(true)
        try {
            return read(getRootInActiveWindow(
                AccessibilityNodeInfo.FLAG_PREFETCH_DESCENDANTS_HYBRID or
                    AccessibilityNodeInfo.FLAG_PREFETCH_UNINTERRUPTIBLE
            ))
        } finally {
            setCacheEnabled(false)
        }
    }

    override fun onUnbind(intent: android.content.Intent): Boolean {
        session?.close()
        if (current === this) current = null
        return super.onUnbind(intent)
    }

    fun liveEvents(enabled: Boolean) {
        val info = serviceInfo ?: return
        info.eventTypes = AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
        if (enabled) {
            info.eventTypes = info.eventTypes or AccessibilityEvent.TYPE_VIEW_FOCUSED or
                AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED or AccessibilityEvent.TYPE_VIEW_SELECTED
        }
        info.notificationTimeout = if (enabled) 0L else 100L
        serviceInfo = info
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        session?.onUiEvent(event)
    }
    override fun onInterrupt() { session?.close() }
    override fun onDestroy() {
        session?.close()
        if (current === this) current = null
        super.onDestroy()
    }
}
