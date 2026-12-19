package com.cityofstars.uniapp.capture

import android.app.Notification
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.Rect
import android.os.Looper
import android.os.PowerManager
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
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
import org.robolectric.util.ReflectionHelpers
import org.robolectric.util.ReflectionHelpers.ClassParameter
import kotlin.math.roundToInt

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class FloatingBallServiceTest {
    private lateinit var controller: ServiceController<FloatingBallService>
    private var serviceDestroyed = false
    private var originalMode: FloatingMode? = null
    private var permissions = CapturePermissions(accessibility = true, overlay = true)
    private var stopCalls = 0
    private val mode = FloatingMode({ permissions }, {}, { stopCalls++ })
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
            if (!serviceDestroyed) controller.destroy()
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
        assertEquals("Could not capture the screen. Try again.", ShadowToast.getTextOfLatestToast())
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
    fun destroyClearsRunningStateWindowNotificationAndReceiver() {
        assertEquals(Service.START_STICKY, service.onStartCommand(null, 0, 1))
        val notificationId = shadowOf(service).lastForegroundNotificationId
        val manager = app.getSystemService(NotificationManager::class.java)
        assertTrue(manager.activeNotifications.any { it.id == notificationId })
        assertTrue(mode.running.value)
        assertEquals(1, windows.size)

        controller.destroy()
        serviceDestroyed = true

        assertFalse(mode.running.value)
        assertTrue(windows.isEmpty())
        assertTrue(shadowOf(service).isForegroundStopped)
        assertTrue(manager.activeNotifications.none { it.id == notificationId })
        assertNoScreenReceiver()
    }

    @Test
    fun accessibilityUnbindRequestsStopOnlyWhenPermissionIsRevoked() {
        assertEquals(Service.START_STICKY, service.onStartCommand(null, 0, 1))
        val accessibility = Robolectric.buildService(CaptureAccessibilityService::class.java).create()
        try {
            accessibility.get().onUnbind(Intent())
            assertEquals(0, stopCalls)
            permissions = permissions.copy(accessibility = false)
            accessibility.get().onUnbind(Intent())
            assertEquals(permissions, mode.permissions.value)
            assertEquals(1, stopCalls)
        } finally {
            accessibility.destroy()
        }
    }

    @Test
    @Config(qualifiers = "w360dp-h800dp-port-mdpi")
    fun configurationChangeKeepsTheBallInTheUsableDisplay() {
        assertEquals(Service.START_STICKY, service.onStartCommand(null, 0, 1))
        val ball = windows.single()
        val params = ball.layoutParams as WindowManager.LayoutParams
        val portraitY = usableDragBounds(ball).second
        drag(ball, x = 0f, deltaY = portraitY.toFloat())
        assertEquals(portraitY, params.y)

        val windowManager = ball.context.getSystemService(WindowManager::class.java)
        val portraitBounds = Rect(windowManager.currentWindowMetrics.bounds)
        // The overlay has its own window context. Update its bounds as the framework would on rotation.
        val windowConfig = ReflectionHelpers.getField<Any>(ball.resources.configuration, "windowConfiguration")
        fun setBounds(bounds: Rect) {
            ReflectionHelpers.callInstanceMethod<Unit>(
                windowConfig, "setBounds", ClassParameter.from(Rect::class.java, bounds),
            )
        }
        try {
            setBounds(Rect(0, 0, portraitBounds.height(), portraitBounds.width()))
            service.onConfigurationChanged(Configuration(app.resources.configuration).apply {
                orientation = Configuration.ORIENTATION_LANDSCAPE
            })

            val landscapeY = usableDragBounds(ball).second
            assertTrue(landscapeY < portraitY)
            assertEquals(landscapeY, params.y)
            assertEquals(View.VISIBLE, ball.visibility)
        } finally {
            setBounds(portraitBounds)
        }
    }

    @Test
    fun dragSnapsToEitherEdgeWithoutTriggeringCapture() {
        assertEquals(Service.START_STICKY, service.onStartCommand(null, 0, 1))
        val ball = windows.single()
        val params = ball.layoutParams as WindowManager.LayoutParams
        val rightEdge = usableDragBounds(ball).first
        assertTrue(rightEdge > 0)
        val rightRelease = (rightEdge * .6f).roundToInt()
        val leftRelease = (rightEdge * .4f).roundToInt()
        drag(ball, x = rightRelease.toFloat(), afterMove = { assertEquals(rightRelease, params.x) })
        assertEquals(rightEdge, params.x)
        drag(ball, x = (leftRelease - rightEdge).toFloat(), afterMove = { assertEquals(leftRelease, params.x) })
        assertEquals(0, params.x)
        assertEquals(0, ShadowToast.shownToastCount())
    }

    private fun drag(view: View, x: Float, deltaY: Float = 0f, afterMove: () -> Unit = {}) {
        fun dispatch(action: Int, dx: Float, dy: Float) {
            val event = MotionEvent.obtain(0, 0, action, 25f + dx, 220f + dy, 0)
            try {
                view.dispatchTouchEvent(event)
            } finally {
                event.recycle()
            }
        }
        dispatch(MotionEvent.ACTION_DOWN, 0f, 0f)
        dispatch(MotionEvent.ACTION_MOVE, x, deltaY)
        afterMove()
        dispatch(MotionEvent.ACTION_UP, x, deltaY)
    }

    private fun usableDragBounds(ball: View): Pair<Int, Int> {
        val metrics = ball.context.getSystemService(WindowManager::class.java).currentWindowMetrics
        val insets = metrics.windowInsets.getInsetsIgnoringVisibility(
            WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout(),
        )
        return (metrics.bounds.width() - insets.left - insets.right - ball.layoutParams.width) to
            (metrics.bounds.height() - insets.top - insets.bottom - ball.layoutParams.height)
    }

    private fun assertNoScreenReceiver() {
        shadowOf(app).assertNoBroadcastListenersOfActionRegistered(service, Intent.ACTION_SCREEN_ON)
    }

    private fun sendScreenEvent(action: String) {
        app.sendBroadcast(Intent(action))
        shadowOf(Looper.getMainLooper()).idle()
    }
}
