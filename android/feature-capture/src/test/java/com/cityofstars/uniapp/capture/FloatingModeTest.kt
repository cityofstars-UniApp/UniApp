package com.cityofstars.uniapp.capture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FloatingModeTest {
    private var permissions = CapturePermissions(accessibility = false, overlay = false)
    private var starts = 0
    private var stops = 0
    private val mode = FloatingMode({ permissions }, { starts++ }, { stops++ })

    @Test
    fun permissionGuidePrioritizesAccessibilityAndRequiresAnotherToggleAfterGrant() {
        assertEquals(CapturePermission.ACCESSIBILITY, mode.enable())
        permissions = CapturePermissions(accessibility = true, overlay = false)
        mode.refresh()
        assertEquals(permissions, mode.permissions.value)
        assertEquals(CapturePermission.OVERLAY, mode.enable())

        permissions = CapturePermissions(accessibility = true, overlay = true)
        mode.refresh()
        assertEquals(permissions, mode.permissions.value)
        assertEquals(0, starts)
        assertFalse(mode.running.value)
        assertNull(mode.enable())
        assertEquals(1, starts)
    }

    @Test
    fun commandsAreIdempotentAndRunningStateFollowsServiceCallbacks() {
        permissions = CapturePermissions(accessibility = true, overlay = true)
        repeat(2) { mode.enable() }
        assertEquals(1, starts)
        assertFalse(mode.running.value)

        mode.serviceStarted()
        mode.enable()
        assertEquals(1, starts)
        assertTrue(mode.running.value)

        repeat(2) { mode.disable() }
        assertEquals(1, stops)
        mode.serviceStopped()
        mode.disable()
        assertFalse(mode.running.value)
        assertEquals(1, stops)
    }

    @Test
    fun resumeRefreshStopsRunningServiceWhenPermissionIsRevoked() {
        permissions = CapturePermissions(accessibility = true, overlay = true)
        mode.serviceStarted()

        permissions = permissions.copy(overlay = false)
        repeat(2) { mode.refresh() }
        assertEquals(permissions, mode.permissions.value)
        assertEquals(1, stops)
        mode.serviceStopped()
        assertFalse(mode.running.value)
    }

    @Test
    fun failedServiceLaunchCanBeRetried() {
        permissions = CapturePermissions(accessibility = true, overlay = true)
        val retryable = FloatingMode(
            { permissions },
            { if (++starts == 1) throw IllegalStateException("start denied") },
            { stops++ },
        )
        retryable.enable()
        assertFalse(retryable.running.value)
        retryable.enable()
        assertEquals(2, starts)
        retryable.serviceStarted()
        assertTrue(retryable.running.value)
    }
}
