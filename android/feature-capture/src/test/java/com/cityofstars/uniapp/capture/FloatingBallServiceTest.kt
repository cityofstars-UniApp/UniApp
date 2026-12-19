package com.cityofstars.uniapp.capture

import android.app.Notification
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Looper
import android.os.PowerManager
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ServiceController
import org.robolectric.annotation.Config
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowToast
import org.robolectric.shadows.ShadowWindowManagerImpl
import kotlin.math.roundToInt

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class FloatingBallServiceTest {
    private lateinit var controller: ServiceController<FloatingBallService>
    private var originalMode: FloatingMode? = null
    private var permissions = CapturePermissions(accessibility = true, overlay = true)
    private val mode = FloatingMode({ permissions }, {}, {})
    private val app get() = RuntimeEnvironment.getApplication()
    private val service get() = controller.get()
    private val windows: List<View>
        get() = Shadow.extract<ShadowWindowManagerImpl>(app.getSystemService(WindowManager::class.java)).views

    @Before
    fun setUp() {
        originalMode = CaptureProcess.floatingMode
        CaptureProcess.floatingMode = mode
        shadowOf(app.getSystemService(PowerManager::class.java)).turnScreenOn(true)
        controller = Robolectric.buildService(FloatingBallService::class.java).create()
    }

    @After
    fun tearDown() {
        try {
            controller.destroy()
        } finally {
            CaptureProcess.floatingMode = originalMode
        }
    }

    @Test
    fun stickyStartAttachesOneBallAndPublishesRunningUntilCleanup() {
        assertEquals(Service.START_STICKY, service.onStartCommand(null, 0, 1))
        assertEquals(Service.START_STICKY, service.onStartCommand(Intent(), 0, 2))
        assertTrue(mode.running.value)

        val ball = windows.single()
        val params = ball.layoutParams as WindowManager.LayoutParams
        val density = ball.resources.displayMetrics.density
        assertEquals((52 * density).roundToInt(), params.width)
        assertEquals((52 * density).roundToInt(), params.height)
        assertEquals(0, params.x)
        assertEquals((200 * density).roundToInt(), params.y)

        val notification = shadowOf(service).lastForegroundNotification
        val channel = app.getSystemService(NotificationManager::class.java)
            .getNotificationChannel(notification.channelId)
        assertEquals(ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE, service.foregroundServiceType)
        assertEquals(NotificationManager.IMPORTANCE_LOW, channel.importance)
        assertTrue(notification.flags and Notification.FLAG_ONGOING_EVENT != 0)

        repeat(2) { ball.performClick() }
        assertEquals("Capture is not available yet", ShadowToast.getTextOfLatestToast())
        assertEquals(2, ShadowToast.shownToastCount())

        sendScreenEvent(Intent.ACTION_SCREEN_OFF)
        assertEquals(View.GONE, ball.visibility)
        sendScreenEvent(Intent.ACTION_SCREEN_ON)
        assertEquals(View.VISIBLE, ball.visibility)

        permissions = permissions.copy(accessibility = false)
        sendScreenEvent(Intent.ACTION_SCREEN_OFF)
        sendScreenEvent(Intent.ACTION_SCREEN_ON)
        assertFalse(mode.running.value)
        assertTrue(windows.isEmpty())
        assertTrue(shadowOf(service).isForegroundStopped)
        assertTrue(shadowOf(service).isStoppedBySelf)
        assertNoScreenReceiver()
    }

    @Test
    fun missingBindingStopsWithoutAttachingAWindowOrReceiver() {
        CaptureProcess.floatingMode = null
        assertEquals(Service.START_NOT_STICKY, service.onStartCommand(Intent(), 0, 1))
        assertTrue(windows.isEmpty())
        assertTrue(shadowOf(service).isStoppedBySelf)
        assertTrue(shadowOf(service).isForegroundStopped)
        assertNoScreenReceiver()
    }

    @Test
    fun stickyRestartWithRevokedPermissionDoesNotAttachBall() {
        permissions = permissions.copy(overlay = false)
        assertEquals(Service.START_NOT_STICKY, service.onStartCommand(null, 0, 1))
        assertTrue(windows.isEmpty())
        assertTrue(shadowOf(service).isStoppedBySelf)
        assertFalse(mode.running.value)
    }

    @Test
    fun dragSnapsToEitherEdgeWithoutTriggeringCapture() {
        assertEquals(Service.START_STICKY, service.onStartCommand(null, 0, 1))
        val ball = windows.single()
        val params = ball.layoutParams as WindowManager.LayoutParams
        drag(ball, 25f, 10_000f)
        assertTrue(params.x > 0)
        drag(ball, params.x.toFloat(), 0f)
        assertEquals(0, params.x)
        assertEquals(0, ShadowToast.shownToastCount())
    }

    private fun drag(view: View, startX: Float, endX: Float) {
        val points = listOf(
            MotionEvent.ACTION_DOWN to startX,
            MotionEvent.ACTION_MOVE to endX,
            MotionEvent.ACTION_UP to endX,
        )
        for ((action, x) in points) {
            val event = MotionEvent.obtain(0, 0, action, x, 220f, 0)
            try {
                view.dispatchTouchEvent(event)
            } finally {
                event.recycle()
            }
        }
    }

    private fun assertNoScreenReceiver() {
        shadowOf(app).assertNoBroadcastListenersOfActionRegistered(service, Intent.ACTION_SCREEN_ON)
    }

    private fun sendScreenEvent(action: String) {
        app.sendBroadcast(Intent(action))
        shadowOf(Looper.getMainLooper()).idle()
    }
}
