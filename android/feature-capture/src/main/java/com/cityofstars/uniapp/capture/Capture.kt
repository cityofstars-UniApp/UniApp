package com.cityofstars.uniapp.capture

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.util.Log
import android.view.accessibility.AccessibilityManager
import android.widget.Toast
import android.accessibilityservice.AccessibilityServiceInfo
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavType
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import androidx.room.Room
import com.cityofstars.uniapp.capture.push.PushService
import com.cityofstars.uniapp.capture.records.FileScreenshotStore
import com.cityofstars.uniapp.capture.records.RecordDatabase
import com.cityofstars.uniapp.capture.records.RecordException
import com.cityofstars.uniapp.capture.records.RecordRepository
import com.cityofstars.uniapp.capture.records.RecordsScreen
import com.cityofstars.uniapp.capture.records.RecordDetailScreen
import com.cityofstars.uniapp.capture.records.TrashScreen
import com.cityofstars.uniapp.llm.LlmService
import com.cityofstars.uniapp.shared.GistCreateService
import com.cityofstars.uniapp.shared.SubAppEntry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class Capture(
    context: Context,
    private val retentionDays: Flow<Int>,
    gistCreateService: GistCreateService,
    isNetworkAvailable: () -> Boolean,
    llm: LlmService,
) {
    private val appContext = context.applicationContext
    private val serviceIntent = Intent(appContext, FloatingBallService::class.java)
    private val floatingMode = FloatingMode(
        readPermissions = { readCapturePermissions(appContext) },
        startService = { appContext.startForegroundService(serviceIntent) },
        stopService = { appContext.stopService(serviceIntent) },
    )
    val entry = SubAppEntry(id = "capture", displayName = "Capture", entryRoute = "capture")
    private val database = Room.databaseBuilder(appContext, RecordDatabase::class.java, "capture-records.db").build()
    private val screenshots = FileScreenshotStore(appContext.filesDir, appContext.resources.displayMetrics.density)
    private val records = RecordRepository(database, screenshots)
    private val push = PushService(records, gistCreateService, isNetworkAvailable)
    private val captureScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val images = TemporaryCaptureImages(appContext.cacheDir, captureScope)
    private val runtime: CaptureRuntime by lazy {
        CaptureRuntime(
            captureScope, images, CaptureOverlayWindow(appContext) { runtime },
            RegionOcr()::recognize, { records.create(it) }, ::showCaptureNotice, llm = llm,
        )
    }
    val pendingCount: Flow<Int?> = records.pendingCount
        .catch { Log.w("Capture", "Cannot read pending count", it) }

    fun startMaintenance(scope: CoroutineScope) {
        images.cleanAtStartup()
        scope.launch {
            try {
                records.purgeExpired(retentionDays.first())
            } catch (failure: RecordException) {
                Log.w("Capture", "Cannot purge expired trash", failure)
            }
            try {
                records.cleanupOrphanScreenshots()
            } catch (failure: RecordException) {
                Log.w("Capture", "Cannot clean up screenshots", failure)
            }
        }
    }

    fun bindServices() {
        CaptureProcess.runtime = runtime
        CaptureProcess.floatingMode = floatingMode
    }

    private fun showCaptureNotice(notice: CaptureNotice) {
        val message = when (notice) {
            CaptureNotice.CAPTURE_FAILED -> R.string.capture_screen_failed
            CaptureNotice.NEED_OCR -> R.string.capture_overlay_need_ocr
            CaptureNotice.DRAW_REGION -> R.string.capture_overlay_draw_region
            CaptureNotice.EMPTY_REGION -> R.string.capture_overlay_empty_region
            CaptureNotice.SAVE_FAILED -> R.string.capture_overlay_save_failed
            CaptureNotice.SAVED -> R.string.capture_overlay_saved
        }
        Toast.makeText(appContext, message, Toast.LENGTH_SHORT).show()
    }

    fun install(
        graph: NavGraphBuilder,
        route: String,
        navigate: (String) -> Unit,
        onBack: () -> Unit,
        onSettings: () -> Unit,
    ) {
        val listRoute = "$route/records"
        val trashRoute = "$listRoute/trash"
        val detailRoute = "$listRoute/detail"
        graph.composable(route) {
            CaptureScreen(floatingMode, pendingCount, onBack, { navigate(listRoute) }, onSettings)
        }
        graph.composable(listRoute) {
            RecordsScreen(records, screenshots, push, onBack, { navigate(trashRoute) }) { id ->
                navigate("$detailRoute/$id")
            }
        }
        graph.composable("$detailRoute/{id}", arguments = listOf(navArgument("id") { type = NavType.StringType })) {
            RecordDetailScreen(it.arguments?.getString("id").orEmpty(), records, screenshots, onBack)
        }
        graph.composable(trashRoute) {
            TrashScreen(records, retentionDays, onBack)
        }
    }
}

internal object CaptureProcess {
    var floatingMode: FloatingMode? = null
    var runtime: CaptureRuntime? = null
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
