package com.cityofstars.uniapp.capture

import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Button
import com.cityofstars.uniapp.capture.records.CropBounds
import com.cityofstars.uniapp.capture.records.FrameImage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowWindowManagerImpl

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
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
            assertEquals(setOf("Save", "Cancel", "Recapture", "Close"), buttons.keys)
            assertTrue(buttons.values.none { it.isEnabled })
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

    private fun ViewGroup.descendants(): List<View> = (0 until childCount).flatMap { index ->
        val child = getChildAt(index)
        if (child is ViewGroup) listOf(child) + child.descendants() else listOf(child)
    }
}
