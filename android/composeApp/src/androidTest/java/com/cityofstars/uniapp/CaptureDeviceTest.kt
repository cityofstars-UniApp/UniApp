package com.cityofstars.uniapp

import android.accessibilityservice.AccessibilityServiceInfo
import android.app.UiAutomation
import android.content.ComponentName
import android.content.Intent
import android.database.sqlite.SQLiteDatabase
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Rect
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.provider.Settings
import android.view.accessibility.AccessibilityManager
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.cityofstars.uniapp.capture.CaptureAccessibilityService
import com.cityofstars.uniapp.capture.FloatingBallService
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CaptureDeviceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val component = ComponentName(context, CaptureAccessibilityService::class.java)
    private val automation by lazy {
        // The default automation connection suppresses the Capture accessibility service.
        instrumentation.getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES).apply {
            serviceInfo = serviceInfo.apply {
                flags = flags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
            }
        }
    }
    private val screenshots get() = File(context.filesDir, "screenshots")
    private val database get() = context.getDatabasePath("capture-records.db")
    private val ball = { node: AccessibilityNodeInfo -> node.contentDescription?.toString() == "Capture" }

    @Test
    fun savesNativeTextAndReopensItsScreenshot() = capture(
        name = "native-text",
        expected = CaptureFixtureActivity.NATIVE_SENTENCE,
    ) { native, _ ->
        tap(native)
    }

    @Test
    fun savesManualRegionOcrAndReopensItsScreenshot() = capture(
        name = "manual-ocr",
        expected = CaptureFixtureActivity.PRINTED_WORD,
    ) { _, printed ->
        // A second tap enters region mode. The canvas word has no accessibility text.
        tap(requireBounds("floating ball", ball))
        // Keep the drag clear of the floating ball at the left edge.
        val region = Rect(printed).apply { inset(width() / 8, height() / 10) }
        shell("input swipe ${region.left} ${region.top} ${region.right} ${region.bottom} 450")
        await<Unit>("selectable OCR result") {
            if (bounds { it.isEditable && it.text?.toString() == CaptureFixtureActivity.PRINTED_WORD } != null) {
                Unit
            } else {
                tap(printed)
                null
            }
        }
    }

    private fun capture(name: String, expected: String, select: (Rect, Rect) -> Unit) {
        assumeTrue(
            "Run via scripts/test-android-device.ps1 on the disposable emulator",
            InstrumentationRegistry.getArguments().getString("captureDevice") == "true",
        )
        check(shell("getprop ro.kernel.qemu") == "1") { "Capture device tests require an emulator" }

        var main: ActivityScenario<MainActivity>? = null
        var fixture: ActivityScenario<CaptureFixtureActivity>? = null
        try {
            clearRecords()
            grantCapturePermissions()
            main = ActivityScenario.launch(MainActivity::class.java)
            clickText("Capture")
            requireText("Accessibility service: Ready")
            requireText("Overlay permission: Ready")
            click("floating mode switch") {
                it.contentDescription?.toString() == "Floating mode" && it.isCheckable
            }
            requireBounds("checked floating mode switch") {
                it.contentDescription?.toString() == "Floating mode" && it.isChecked
            }

            main.close()
            main = null
            fixture = ActivityScenario.launch(CaptureFixtureActivity::class.java)
            requireText(CaptureFixtureActivity.NATIVE_SENTENCE)
            val native = Rect()
            val printed = Rect()
            fixture.onActivity {
                native.set(it.nativeBounds())
                printed.set(it.printedBounds())
            }
            assertTrue(!native.isEmpty && !printed.isEmpty)
            tap(requireBounds("floating ball above fixture", ball))
            requireText("Close")
            requireBounds("floating ball above selection overlay", ball)
            select(native, printed)

            requireBounds("draft containing $expected") { it.isEditable && it.text?.toString() == expected }
            click("enabled Save button") { it.isEnabled && it.text?.toString() == "Save" }
            await("capture overlay to close after save") { true.takeIf { textBounds("Close") == null } }
            assertStoredRecord(expected)

            fixture.close()
            fixture = null
            main = ActivityScenario.launch(MainActivity::class.java)
            clickText("Capture")
            clickText("Records")
            clickText(expected)
            requireText("Record details")
            requireBounds("persisted sentence field") { it.isEditable && it.text?.toString() == expected }
            click("saved screenshot thumbnail") { it.contentDescription?.toString() == "View image" }
            requireBounds("full saved screenshot") {
                it.contentDescription?.toString() == "Full screenshot. Tap to close."
            }
        } catch (failure: Throwable) {
            runCatching {
                val output = "/sdcard/Download/uniapp-device-failures"
                shell("mkdir -p $output")
                shell("screencap -p $output/$name.png")
            }.onFailure(failure::addSuppressed)
            throw failure
        } finally {
            try {
                // Close an open session once any pending save has finished.
                await("capture session to be closable") {
                    true.takeIf { textBounds("Close") == null || bounds { it.isEnabled && it.text?.toString() == "Close" } != null }
                }
                textBounds("Close")?.let(::tap)
                context.stopService(Intent(context, FloatingBallService::class.java))
                await("floating service windows to be removed") {
                    true.takeIf { bounds(ball) == null && textBounds("Close") == null }
                }
                instrumentation.waitForIdleSync()
                clearRecords()
            } finally {
                fixture?.close()
                main?.close()
            }
        }
    }

    private fun grantCapturePermissions() {
        val setting = Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        val services = shell("settings get secure $setting").split(':').filter { it.isNotBlank() && it != "null" }
        val service = component.flattenToString()
        shell("settings put secure $setting ${(services + service).distinct().joinToString(":")}")
        shell("settings put secure accessibility_enabled 1")
        shell("appops set ${context.packageName} SYSTEM_ALERT_WINDOW allow")
        assertTrue(shell("settings get secure $setting").split(':').contains(service))
        assertEquals("1", shell("settings get secure accessibility_enabled"))
        val manager = context.getSystemService(AccessibilityManager::class.java)
        await("Android to apply both Capture permissions") {
            val enabled = manager.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
            true.takeIf {
                Settings.canDrawOverlays(context) && enabled.any {
                    val info = it.resolveInfo.serviceInfo
                    ComponentName(info.packageName, info.name) == component
                }
            }
        }
    }

    private fun assertStoredRecord(expected: String) {
        val path = openDatabase(SQLiteDatabase.OPEN_READONLY).use { db ->
            db.rawQuery("SELECT sentence, sourcePackage, screenshotPath FROM records", null).use { rows ->
                assertEquals("Exactly one Capture record", 1, rows.count)
                assertTrue(rows.moveToFirst())
                assertEquals(expected, rows.getString(0))
                assertEquals(context.packageName, rows.getString(1))
                rows.getString(2)
            }
        }
        val crop = File(context.filesDir, path).canonicalFile
        assertEquals(screenshots.canonicalFile, crop.parentFile)
        assertTrue("Screenshot is a private PNG file", crop.isFile && crop.extension == "png")
        val bitmap = checkNotNull(BitmapFactory.decodeFile(crop.path)) { "Unreadable Capture crop $crop" }
        try {
            assertTrue("Screenshot contains fixture ink", (0 until bitmap.height step 4).any { y ->
                (0 until bitmap.width step 4).any { x -> bitmap.getPixel(x, y) == Color.BLACK }
            })
        } finally {
            bitmap.recycle()
        }
    }

    private fun clearRecords() {
        // Keep Room's live connection and schema. A newly opened Records screen queries this database.
        if (database.exists()) openDatabase(SQLiteDatabase.OPEN_READWRITE).use { it.delete("records", null, null) }
        assertTrue("Could not clear test screenshots", screenshots.deleteRecursively())
    }

    private fun openDatabase(flags: Int) = SQLiteDatabase.openDatabase(database.path, null, flags)

    private fun clickText(text: String) = tap(requireText(text))
    private fun requireText(text: String) = await("visible text '$text'") { textBounds(text) }
    private fun textBounds(text: String) = bounds { it.text?.toString() == text }

    private fun click(label: String, match: (AccessibilityNodeInfo) -> Boolean) = tap(requireBounds(label, match))

    private fun requireBounds(label: String, match: (AccessibilityNodeInfo) -> Boolean) =
        await(label) { bounds(match) }

    private fun tap(rect: Rect) {
        shell("input tap ${rect.centerX()} ${rect.centerY()}")
    }

    private fun bounds(match: (AccessibilityNodeInfo) -> Boolean): Rect? =
        automation.windows.firstNotNullOfOrNull { window -> window.root?.let { findBounds(it, match) } }

    private fun findBounds(node: AccessibilityNodeInfo, match: (AccessibilityNodeInfo) -> Boolean): Rect? {
        if (node.isVisibleToUser && match(node)) {
            return Rect().also(node::getBoundsInScreen).takeUnless { it.isEmpty }
        }
        return (0 until node.childCount).firstNotNullOfOrNull { index ->
            node.getChild(index)?.let { findBounds(it, match) }
        }
    }

    private fun shell(command: String): String =
        ParcelFileDescriptor.AutoCloseInputStream(automation.executeShellCommand(command))
            .bufferedReader().use { it.readText().trim() }

    private fun <T : Any> await(label: String, observe: () -> T?): T {
        val end = SystemClock.elapsedRealtime() + WAIT_MS
        do {
            observe()?.let { return it }
            SystemClock.sleep(100)
        } while (SystemClock.elapsedRealtime() < end)
        throw AssertionError("Timed out waiting for $label")
    }

    private companion object {
        const val WAIT_MS = 20_000L
    }
}
