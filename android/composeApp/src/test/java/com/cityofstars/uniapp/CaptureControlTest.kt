package com.cityofstars.uniapp

import android.accessibilityservice.AccessibilityServiceInfo
import android.app.Service
import android.content.pm.ResolveInfo
import android.content.pm.ServiceInfo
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
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSettings
import org.robolectric.util.ReflectionHelpers

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CaptureControlTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test
    fun resumeRefreshesReadinessAndPermissionGuideKeepsTheSwitchOff() {
        val floatingMode = compose.onNodeWithContentDescription("Floating mode")
        compose.onNodeWithText("Capture").performClick()
        compose.onNodeWithText("Accessibility service: Not enabled").assertIsDisplayed()
        compose.onNodeWithText("Overlay permission: Not enabled").assertIsDisplayed()
        floatingMode.assertIsOff().performClick()
        compose.onNodeWithText("Enable UniApp Capture in Accessibility settings", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Cancel").performClick()

        pauseAndResume { enableAccessibility() }
        compose.onNodeWithText("Accessibility service: Ready").assertIsDisplayed()
        compose.onNodeWithText("Overlay permission: Not enabled").assertIsDisplayed()
        floatingMode.assertIsOff().performClick()
        compose.onNodeWithText("Allow UniApp to display over other apps", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Cancel").performClick()

        pauseAndResume { ShadowSettings.setCanDrawOverlays(true) }
        compose.onNodeWithText("Overlay permission: Ready").assertIsDisplayed()
        floatingMode.assertIsOff()
    }

    @Test
    fun reopeningCaptureReflectsRunningServiceAndRevocationTurnsSwitchOff() {
        compose.onNodeWithText("Capture").performClick()
        pauseAndResume {
            enableAccessibility()
            ShadowSettings.setCanDrawOverlays(true)
        }
        val floatingMode = compose.onNodeWithContentDescription("Floating mode")
        floatingMode.assertIsOff().performClick()
        val controller = Robolectric.buildService(FloatingBallService::class.java).create()
        try {
            assertEquals(Service.START_STICKY, controller.get().onStartCommand(null, 0, 1))
            floatingMode.assertIsOn()
            compose.onNodeWithText("Back").performClick()
            compose.onNodeWithText("Capture").performClick()
            floatingMode.assertIsOn()
            pauseAndResume { ShadowSettings.setCanDrawOverlays(false) }
            floatingMode.assertIsOff()
        } finally {
            controller.destroy()
        }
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
