package com.cityofstars.uniapp.capture

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Rect
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.cityofstars.uniapp.capture.records.CropBounds
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class CaptureAccessibilityService : AccessibilityService() {
    private var runtime: CaptureRuntime? = null
    private var token: Any? = null

    override fun onServiceConnected() {
        super.onServiceConnected()
        val floatingMode = CaptureProcess.floatingMode
        if (floatingMode == null) {
            disableSelf()
            return
        }
        val capture = CaptureProcess.runtime
        runtime = capture
        token = capture?.connectSource(object : CaptureSource {
            override suspend fun screenshot(): Bitmap = takeCaptureScreenshot()
            override suspend fun nativeText(): NativeText = readNativeText()
        })
        floatingMode.refresh()
    }

    override fun onUnbind(intent: Intent?): Boolean {
        disconnect()
        CaptureProcess.floatingMode?.refresh()
        return super.onUnbind(intent)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit
    override fun onInterrupt() = Unit

    override fun onDestroy() {
        disconnect()
        super.onDestroy()
    }

    private fun disconnect() {
        token?.let { runtime?.disconnectSource(it) }
        token = null
        runtime = null
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private suspend fun takeCaptureScreenshot(): Bitmap = suspendCancellableCoroutine { continuation ->
        takeScreenshot(Display.DEFAULT_DISPLAY, mainExecutor, object : TakeScreenshotCallback {
            override fun onSuccess(result: ScreenshotResult) {
                val buffer = result.hardwareBuffer
                try {
                    if (continuation.isActive) {
                        val bitmap = Bitmap.wrapHardwareBuffer(buffer, result.colorSpace)
                            ?: throw IOException("The screen image is unavailable")
                        continuation.resume(bitmap) { bitmap.recycle() }
                    }
                } catch (failure: Exception) {
                    if (continuation.isActive) continuation.resumeWithException(failure)
                } finally {
                    buffer.close()
                }
            }

            override fun onFailure(errorCode: Int) {
                if (continuation.isActive) {
                    continuation.resumeWithException(IOException("Accessibility screenshot failed ($errorCode)"))
                }
            }
        })
    }

    private suspend fun readNativeText(): NativeText = suspendCancellableCoroutine { continuation ->
        // A blocked accessibility binder must not prevent the main-thread timeout from restoring the windows.
        Dispatchers.IO.dispatch(EmptyCoroutineContext, Runnable {
            if (continuation.isActive) {
                try {
                    continuation.resume(snapshotNodes { continuation.isActive })
                } catch (failure: Exception) {
                    if (continuation.isActive) continuation.resumeWithException(failure)
                }
            }
        })
    }

    @Suppress("DEPRECATION") // On API 30–32 the framework still pools accessibility nodes.
    private fun snapshotNodes(active: () -> Boolean): NativeText {
        val root = rootInActiveWindow ?: return NativeText("", emptyList())
        val pending = ArrayDeque<Pair<AccessibilityNodeInfo, Int>>()
        val nodes = mutableListOf<NativeNode>()
        pending.addLast(root to 0)
        try {
            val source = root.packageName?.toString().orEmpty()
            val bounds = Rect()
            while (pending.isNotEmpty() && active() && nodes.size <= 3000) {
                val (node, depth) = pending.removeLast()
                try {
                    node.text?.toString()?.takeIf { it.isNotBlank() }?.let { text ->
                        node.getBoundsInScreen(bounds)
                        nodes.add(
                            NativeNode(
                                node.className?.toString().orEmpty(), text,
                                CropBounds(bounds.left, bounds.top, bounds.right, bounds.bottom),
                            ),
                        )
                    }
                    if (depth < 60) {
                        for (index in node.childCount - 1 downTo 0) {
                            if (!active()) break
                            node.getChild(index)?.let { pending.addLast(it to depth + 1) }
                        }
                    }
                } finally {
                    node.recycle()
                }
            }
            return NativeText(source, nodes)
        } finally {
            pending.forEach { (node, _) -> node.recycle() }
        }
    }
}
