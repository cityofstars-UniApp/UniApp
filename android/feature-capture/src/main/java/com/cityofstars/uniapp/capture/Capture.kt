package com.cityofstars.uniapp.capture

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.view.accessibility.AccessibilityManager
import android.accessibilityservice.AccessibilityServiceInfo
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import com.cityofstars.uniapp.shared.SubAppEntry

class Capture(context: Context) {
    private val appContext = context.applicationContext
    private val serviceIntent = Intent(appContext, FloatingBallService::class.java)
    private val floatingMode = FloatingMode(
        readPermissions = { readCapturePermissions(appContext) },
        startService = { appContext.startForegroundService(serviceIntent) },
        stopService = { appContext.stopService(serviceIntent) },
    )
    val entry = SubAppEntry(id = "capture", displayName = "Capture", entryRoute = "capture")

    fun bindServices() {
        CaptureProcess.floatingMode = floatingMode
    }

    fun install(graph: NavGraphBuilder, route: String, onBack: () -> Unit) {
        graph.composable(route) { CaptureScreen(floatingMode, onBack) }
    }
}

internal object CaptureProcess {
    var floatingMode: FloatingMode? = null
}

private fun readCapturePermissions(context: Context): CapturePermissions {
    val component = ComponentName(context, CaptureAccessibilityService::class.java)
    val manager = context.getSystemService(AccessibilityManager::class.java)
    val accessibility = manager.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
        .any {
            val service = it.resolveInfo.serviceInfo
            ComponentName(service.packageName, service.name) == component
        }
    return CapturePermissions(accessibility, Settings.canDrawOverlays(context))
}
