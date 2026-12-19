package com.cityofstars.uniapp.capture

import android.accessibilityservice.AccessibilityService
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

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() = Unit
}
