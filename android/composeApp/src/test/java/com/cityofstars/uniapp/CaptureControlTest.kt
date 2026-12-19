package com.cityofstars.uniapp

import android.accessibilityservice.AccessibilityServiceInfo
import android.content.ComponentName
import android.content.pm.ResolveInfo
import android.content.pm.ServiceInfo
import android.net.Uri
import android.provider.Settings
import android.view.accessibility.AccessibilityManager
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.Lifecycle
import com.cityofstars.uniapp.capture.CaptureAccessibilityService
import com.cityofstars.uniapp.capture.FloatingBallService
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ServiceController
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSettings
import org.robolectric.util.ReflectionHelpers

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CaptureControlTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()
    private val app get() = compose.activity.application
    private val serviceComponent get() = ComponentName(app, FloatingBallService::class.java)
    private val floatingMode get() = compose.onNodeWithContentDescription("Floating mode")

    @Test
    fun resumeRefreshesReadinessAndPermissionGuideKeepsTheSwitchOff() {
        compose.onNodeWithText("Capture").performClick()
        compose.onNodeWithText("Accessibility service: Not enabled").assertIsDisplayed()
        compose.onNodeWithText("Overlay permission: Not enabled").assertIsDisplayed()
        floatingMode.assertIsOff().performClick()
        compose.onNodeWithText("Enable UniApp Capture in Accessibility settings", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Open settings").performClick()
        assertEquals(Settings.ACTION_ACCESSIBILITY_SETTINGS, shadowOf(compose.activity).nextStartedActivity.action)

        pauseAndResume { enableAccessibility() }
        compose.onNodeWithText("Accessibility service: Ready").assertIsDisplayed()
        compose.onNodeWithText("Overlay permission: Not enabled").assertIsDisplayed()
        floatingMode.assertIsOff().performClick()
        compose.onNodeWithText("Allow UniApp to display over other apps", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Open settings").performClick()
        val overlaySettings = shadowOf(compose.activity).nextStartedActivity
        assertEquals(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, overlaySettings.action)
        assertEquals(Uri.fromParts("package", app.packageName, null), overlaySettings.data)

        pauseAndResume { ShadowSettings.setCanDrawOverlays(true) }
        compose.onNodeWithText("Overlay permission: Ready").assertIsDisplayed()
        floatingMode.assertIsOff()
        assertNull(shadowOf(app).peekNextStartedService())
    }

    @Test
    fun missingSettingsActivityShowsPermissionFallback() {
        compose.onNodeWithText("Capture").performClick()
        val shadowApp = shadowOf(app)
        shadowApp.checkActivities(true)
        try {
            floatingMode.assertIsOff().performClick()
            compose.onNodeWithText("Open settings").performClick()
            compose.onNodeWithText("Open your device settings to grant this permission.").assertIsDisplayed()
            floatingMode.assertIsOff()
            assertNull(shadowApp.peekNextStartedService())
        } finally {
            shadowApp.checkActivities(false)
        }
    }

    @Test
    fun switchStartsAndStopsFloatingServiceThroughTheAssembly() {
        openCaptureWithPermissions()
        val controller = startServiceFromSwitch()
        try {
            floatingMode.assertIsOn()
            compose.onNodeWithText("Back").performClick()
            compose.onNodeWithText("Capture").performClick()
            floatingMode.assertIsOn().performClick()
            assertEquals(serviceComponent, shadowOf(app).nextStoppedService?.component)
        } finally {
            controller.destroy()
        }
        floatingMode.assertIsOff()
    }

    @Test
    fun revocationOnResumeStopsFloatingServiceAndTurnsSwitchOff() {
        openCaptureWithPermissions()
        val controller = startServiceFromSwitch()
        try {
            floatingMode.assertIsOn()
            pauseAndResume { ShadowSettings.setCanDrawOverlays(false) }
            assertEquals(serviceComponent, shadowOf(app).nextStoppedService?.component)
            floatingMode.assertIsOff()
        } finally {
            controller.destroy()
        }
    }

    private fun openCaptureWithPermissions() {
        compose.onNodeWithText("Capture").performClick()
        pauseAndResume {
            enableAccessibility()
            ShadowSettings.setCanDrawOverlays(true)
        }
    }

    private fun startServiceFromSwitch(): ServiceController<FloatingBallService> {
        floatingMode.assertIsOff().performClick()
        val started = shadowOf(app).nextStartedService
        assertNotNull("Turning on Floating mode must start the service", started)
        assertEquals(serviceComponent, started.component)
        // Robolectric records the app's request; deliver that same Intent to the service.
        return Robolectric.buildService(FloatingBallService::class.java, started).create().startCommand(0, 1)
    }

    private fun enableAccessibility() {
        val activity = compose.activity
        val manager = activity.getSystemService(AccessibilityManager::class.java)
        val info = AccessibilityServiceInfo()
        val component = ResolveInfo().apply {
            serviceInfo = ServiceInfo().apply {
                packageName = activity.packageName
                name = CaptureAccessibilityService::class.java.name
            }
        }
        ReflectionHelpers.setField(info, "mResolveInfo", component)
        shadowOf(manager).setEnabledAccessibilityServiceList(listOf(info))
    }

    private fun pauseAndResume(changePermission: () -> Unit) {
        compose.activityRule.scenario.moveToState(Lifecycle.State.STARTED)
        compose.runOnUiThread(changePermission)
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
    }
}
