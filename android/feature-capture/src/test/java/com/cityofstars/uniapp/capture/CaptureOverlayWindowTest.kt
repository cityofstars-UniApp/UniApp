package com.cityofstars.uniapp.capture

import android.graphics.Bitmap
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.ScrollView
import android.widget.TextView
import com.cityofstars.uniapp.capture.records.CropBounds
import com.cityofstars.uniapp.capture.records.FrameImage
import com.cityofstars.uniapp.capture.records.NewRecord
import com.cityofstars.uniapp.llm.LlmError
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.annotation.RealObject
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowView
import org.robolectric.shadows.ShadowWindowManagerImpl

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@OptIn(ExperimentalCoroutinesApi::class)
class CaptureOverlayWindowTest {
    @Test fun fullScreenOverlayConsumesTouchesAndDisablesActionsWhileSaving() {
        val context = RuntimeEnvironment.getApplication()
        val manager = context.getSystemService(WindowManager::class.java)
        val shadow = Shadow.extract<ShadowWindowManagerImpl>(manager)
        val overlay = CaptureOverlayWindow(context) { error("A disabled action fired") }
        val blocks = listOf(TextBlock("Saved words", CropBounds(1, 2, 50, 20)))
        val frame = CaptureFrame(FrameImage("frame.png", 100, 100), blocks, "source.app", 123)
        val session = CaptureSession(frame, draft = CaptureDraft(blocks, " "))
        try {
            overlay.render(session)
            val root = shadow.views.single() as ViewGroup
            val params = root.layoutParams as WindowManager.LayoutParams
            assertEquals(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, params.type)
            assertEquals(WindowManager.LayoutParams.MATCH_PARENT, params.width)
            assertEquals(WindowManager.LayoutParams.MATCH_PARENT, params.height)
            assertEquals(0, params.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE)
            val buttons = root.descendants().filterIsInstance<Button>().associateBy { it.text.toString() }
            assertFalse(buttons.getValue("Save").isEnabled)
            assertTrue(buttons.getValue("Recapture").isEnabled)
            overlay.render(session.copy(draft = CaptureDraft(blocks, "Edited")))
            assertTrue(buttons.getValue("Save").isEnabled)
            overlay.render(session.copy(saving = true))
            assertTrue(listOf("Save", "Cancel", "Recapture", "Close").none { buttons.getValue(it).isEnabled })
            val surface = root.descendants().filterIsInstance<SelectionView>().single()
            val down = MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, 4f, 5f, 0)
            try {
                assertTrue(surface.onTouchEvent(down))
            } finally {
                down.recycle()
            }
        } finally {
            overlay.close()
        }
        assertTrue(shadow.views.isEmpty())
    }

    @Test fun aiControlsStayInTheSameWindowAndCloseStaysEnabledWhileSending() {
        val context = RuntimeEnvironment.getApplication()
        val shadow = Shadow.extract<ShadowWindowManagerImpl>(context.getSystemService(WindowManager::class.java))
        val overlay = CaptureOverlayWindow(context) { error("Render should not cause a request") }
        val blocks = listOf(TextBlock("A sentence", CropBounds(1, 2, 50, 20)))
        val frame = CaptureFrame(FrameImage("frame.png", 100, 100), blocks, "source.app", 123)
        val native = CaptureSession(frame, draft = CaptureDraft(blocks, "A sentence"))
        try {
            overlay.render(native.copy(draft = null))
            val root = shadow.views.single() as ViewGroup
            val buttons = root.descendants().filterIsInstance<Button>().associateBy { it.text.toString() }
            assertEquals(View.GONE, buttons.getValue("Ask AI").visibility)
            overlay.render(native.copy(mode = BallState.RUBBER))
            assertEquals(View.GONE, buttons.getValue("Ask AI").visibility)
            overlay.render(native)
            assertEquals(View.VISIBLE, buttons.getValue("Ask AI").visibility)
            overlay.render(native.copy(mode = BallState.RESULT))
            assertEquals(View.VISIBLE, buttons.getValue("Ask AI").visibility)
            val sending = native.copy(aiExpanded = true, ai = CaptureAiState.Sending)
            overlay.render(sending)
            assertTrue(root === shadow.views.single())
            assertTrue(buttons.getValue("Close").isEnabled)
            assertTrue(buttons.getValue("Cancel AI").isEnabled)
            assertEquals(View.VISIBLE, buttons.getValue("Cancel AI").visibility)
            assertTrue(listOf("Save", "Cancel", "Recapture", "Translate", "Explain", "Ask").none {
                buttons.getValue(it).isEnabled
            })
            assertTrue(root.descendants().filterIsInstance<EditText>().none(View::isEnabled))
            overlay.render(sending.copy(ai = CaptureAiState.Answer("translated", "chat-model")))
            assertTrue(buttons.getValue("Save").isEnabled)
            assertTrue(root.descendants().filterIsInstance<TextView>().any { it.text.toString() == "chat-model\ntranslated" })
            overlay.render(sending.copy(ai = CaptureAiState.Error(LlmError.NOT_CONFIGURED)))
            assertTrue(buttons.getValue("Save").isEnabled)
            assertEquals(View.GONE, buttons.getValue("Retry").visibility)
            overlay.render(sending.copy(ai = CaptureAiState.Error(LlmError.INVALID_RESPONSE)))
            assertEquals(View.VISIBLE, buttons.getValue("Retry").visibility)
        } finally {
            overlay.close()
        }
    }

    @Test
    @Config(shadows = [SelectionOriginShadow::class])
    fun nativeAndRubberGesturesAndConfirmationControlsReachTheRuntime() = runTest {
        val context = RuntimeEnvironment.getApplication()
        val manager = context.getSystemService(WindowManager::class.java)
        val shadow = Shadow.extract<ShadowWindowManagerImpl>(manager)
        lateinit var runtime: CaptureRuntime
        val overlay = CaptureOverlayWindow(context) { runtime }
        val removed = mutableListOf<FrameImage>()
        val regions = mutableListOf<CropBounds>()
        val writes = mutableListOf<NewRecord>()
        var sequence = 0
        val nativeBounds = CropBounds(52, 77, 160, 98)
        val ocrBounds = CropBounds(72, 115, 105, 132)
        val images = object : CaptureImages {
            override suspend fun save(bitmap: Bitmap): FrameImage =
                FrameImage("frame-${++sequence}", bitmap.width, bitmap.height).also { bitmap.recycle() }

            override fun remove(image: FrameImage) {
                removed.add(image)
            }
        }
        runtime = CaptureRuntime(
            this, images, overlay,
            { _, region ->
                regions.add(region)
                listOf(TextBlock("OCR words", ocrBounds))
            },
            { writes.add(it) },
            {},
            { 456 },
        )
        runtime.connectSource(object : CaptureSource {
            override suspend fun screenshot() = Bitmap.createBitmap(400, 400, Bitmap.Config.ARGB_8888)
            override suspend fun nativeText() =
                NativeText("source.app", listOf(NativeNode("TextView", "user said Native words", nativeBounds)))
        })
        val colors = mutableListOf<Int>()
        val token = runtime.connectBall(object : CaptureBall {
            override fun renderState(state: BallState) {
                colors += state.color
            }

            override suspend fun hideForCapture() = Unit
            override fun restore(host: android.widget.FrameLayout?) = Unit
        })
        fun root() = shadow.views.single() as ViewGroup
        fun editor() = root().descendants().filterIsInstance<EditText>().single { it.hint == "Sentence" }
        fun button(label: String) = root().descendants().filterIsInstance<Button>().single { it.text == label }
        fun surface() = root().descendants().filterIsInstance<SelectionView>().single()
        fun panel() = root().descendants().filterIsInstance<ScrollView>().single()
        try {
            runtime.ballClick(token)
            runCurrent()
            root().layout(0, 0, 400, 400)
            surface().layout(37, 53, 337, 353)
            dragOnScreen(surface(), 60, 84, 120, 90)
            assertEquals(View.VISIBLE, panel().visibility)
            assertEquals("Native words", editor().text.toString())
            assertTrue(button("Cancel").performClick())
            assertEquals(View.GONE, panel().visibility)
            assertTrue(removed.isEmpty())

            dragOnScreen(surface(), 60, 84, 120, 90)
            editor().setText("Discard on recapture")
            assertTrue(button("Recapture").performClick())
            runCurrent()
            assertEquals(View.GONE, panel().visibility)
            assertEquals(listOf("frame-1"), removed.map { it.path })

            runtime.ballClick(token)
            dragOnScreen(surface(), 132, 148, 64, 106)
            runCurrent()
            assertEquals(listOf(CropBounds(64, 106, 132, 148)), regions)
            dragOnScreen(surface(), 74, 116, 100, 128)
            assertEquals("OCR words", editor().text.toString())
            editor().setText(" ")
            assertFalse(button("Save").isEnabled)
            editor().setText("Edited in the overlay")
            assertTrue(button("Save").isEnabled)
            assertTrue(button("Save").performClick())
            runCurrent()
            val saved = writes.single()
            assertEquals("Edited in the overlay", saved.sentence)
            assertEquals(ocrBounds, saved.cropBounds)
            assertEquals("frame-2", saved.frameImage.path)
            assertTrue(shadow.views.isEmpty())
            assertEquals(0xC4194D5D.toInt(), colors.last())

            runtime.ballClick(token)
            runCurrent()
            assertEquals(0xC41E88E5.toInt(), colors.last())
            assertTrue(button("Close").performClick())
            assertTrue(shadow.views.isEmpty())
            assertEquals(0xC4194D5D.toInt(), colors.last())
            assertEquals(listOf("frame-1", "frame-2", "frame-3"), removed.map { it.path })
        } finally {
            runtime.close()
            overlay.close()
        }
    }

    private fun dragOnScreen(surface: View, fromX: Int, fromY: Int, toX: Int, toY: Int) {
        val origin = IntArray(2)
        surface.getLocationOnScreen(origin)
        assertTrue(origin[0] != 0 && origin[1] != 0)
        fun dispatch(action: Int, x: Int, y: Int) {
            val event = MotionEvent.obtain(0, 0, action, (x - origin[0]).toFloat(), (y - origin[1]).toFloat(), 0)
            try {
                assertTrue(surface.dispatchTouchEvent(event))
            } finally {
                event.recycle()
            }
        }
        dispatch(MotionEvent.ACTION_DOWN, fromX, fromY)
        dispatch(MotionEvent.ACTION_MOVE, (fromX + toX) / 2, (fromY + toY) / 2)
        dispatch(MotionEvent.ACTION_UP, toX, toY)
    }

    private fun ViewGroup.descendants(): List<View> = (0 until childCount).flatMap { index ->
        val child = getChildAt(index)
        if (child is ViewGroup) listOf(child) + child.descendants() else listOf(child)
    }

    @Implements(View::class)
    class SelectionOriginShadow : ShadowView() {
        @RealObject private lateinit var view: View

        @Implementation
        override fun getLocationOnScreen(location: IntArray) {
            if (view is SelectionView) {
                // The window-manager shadow records overlay views without attaching a real view root.
                location[0] = view.left
                location[1] = view.top
            } else {
                super.getLocationOnScreen(location)
            }
        }
    }
}
