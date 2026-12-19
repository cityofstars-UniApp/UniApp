package com.cityofstars.uniapp.capture

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.view.accessibility.AccessibilityEvent

class CaptureAccessibilityService : AccessibilityService() {
    override fun onServiceConnected() {
        super.onServiceConnected()
        val floatingMode = CaptureProcess.floatingMode
        if (floatingMode == null) {
            disableSelf()
            return
        }
        floatingMode.refresh()
    }

    override fun onUnbind(intent: Intent?): Boolean {
        CaptureProcess.floatingMode?.refresh()
        return super.onUnbind(intent)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() = Unit
}
