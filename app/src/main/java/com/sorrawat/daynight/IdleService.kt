package com.sorrawat.daynight

import android.accessibilityservice.AccessibilityService
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent

/** Optional: tells MonitorService that the Android screen is being touched, so the timeout restarts. */
class IdleService : AccessibilityService() {
    companion object { @Volatile var connected = false }

    override fun onServiceConnected() { connected = true }
    override fun onDestroy() { connected = false; super.onDestroy() }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) { MonitorState.touch() }
    override fun onKeyEvent(event: KeyEvent?): Boolean { MonitorState.touch(); return false }
    override fun onInterrupt() {}
}
