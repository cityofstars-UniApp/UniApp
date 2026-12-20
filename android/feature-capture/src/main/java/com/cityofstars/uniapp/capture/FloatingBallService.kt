package com.cityofstars.uniapp.capture

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.Toast
import kotlinx.coroutines.delay

class FloatingBallService : Service() {
    private var mode: FloatingMode? = null
    private var ball: FloatingBallWindow? = null
    private var receiverRegistered = false
    private var foreground = false
    private var runtime: CaptureRuntime? = null
    private var token: Any? = null
    private var screenOn = false

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    screenOn = false
                    token?.let { runtime?.suspendBall(it) }
                    ball?.showStandalone(false)
                }
                Intent.ACTION_SCREEN_ON -> {
                    screenOn = true
                    if (mode?.refresh()?.firstMissing == null) ball?.showStandalone(true) else stopSafely()
                }
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val floatingMode = CaptureProcess.floatingMode
        mode = floatingMode
        try {
            // Fulfill the foreground-start contract even if this start must stop immediately.
            if (!foreground) promote()
            if (floatingMode == null || floatingMode.refresh().firstMissing != null) {
                if (floatingMode == null) Log.e(TAG, "Capture process binding is missing")
                return stopSafely()
            }
            if (ball == null) {
                screenOn = getSystemService(PowerManager::class.java).isInteractive
                val window = FloatingBallWindow(this, ::onBallClick)
                window.showStandalone(screenOn)
                ball = window
                val capture = CaptureProcess.runtime
                runtime = capture
                token = capture?.connectBall(object : CaptureBall {
                    override fun renderState(state: BallState) = window.renderState(state)

                    override suspend fun hideForCapture() {
                        window.show(false)
                        // Let WindowManager commit the visibility changes before requesting the screenshot.
                        delay(50)
                    }

                    override fun restore(host: FrameLayout?) {
                        if (host != null && screenOn) window.showIn(host) else window.showStandalone(screenOn)
                    }
                })
                registerScreenReceiver()
                floatingMode.serviceStarted()
            }
            return START_STICKY
        } catch (failure: SecurityException) {
            Log.w(TAG, "Floating mode lost a required capability", failure)
        } catch (failure: IllegalStateException) {
            Log.w(TAG, "Floating mode could not start", failure)
        } catch (failure: WindowManager.BadTokenException) {
            Log.w(TAG, "The floating ball window could not attach", failure)
        } catch (failure: WindowManager.InvalidDisplayException) {
            Log.w(TAG, "The floating ball display is unavailable", failure)
        }
        return stopSafely()
    }

    override fun onDestroy() {
        release()
        super.onDestroy()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        token?.let { runtime?.suspendBall(it) }
        ball?.showStandalone(screenOn)
    }

    private fun onBallClick() {
        if (mode?.refresh()?.firstMissing != null) {
            stopSafely()
            return
        }
        val connected = token
        if (connected != null) {
            if (screenOn) runtime?.ballClick(connected)
            return
        }
        Toast.makeText(this, R.string.capture_screen_failed, Toast.LENGTH_SHORT).show()
    }

    private fun promote() {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, getString(R.string.capture_notification_channel), NotificationManager.IMPORTANCE_LOW)
                .apply { setSound(null, null) },
        )
        val notification = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_capture)
            .setContentTitle(getString(R.string.capture_notification_title))
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
        foreground = true
    }

    private fun registerScreenReceiver() {
        val filter = IntentFilter(Intent.ACTION_SCREEN_OFF).apply { addAction(Intent.ACTION_SCREEN_ON) }
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(screenReceiver, filter, RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(screenReceiver, filter)
        }
        receiverRegistered = true
    }

    private fun stopSafely(): Int {
        release()
        stopSelf()
        return START_NOT_STICKY
    }

    private fun release() {
        token?.let { runtime?.disconnectBall(it) }
        token = null
        runtime = null
        if (receiverRegistered) {
            unregisterReceiver(screenReceiver)
            receiverRegistered = false
        }
        ball?.detach()
        ball = null
        screenOn = false
        if (foreground) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            foreground = false
        }
        mode?.serviceStopped()
        mode = null
    }

    private companion object {
        const val TAG = "FloatingBallService"
        const val CHANNEL = "capture_floating_mode"
        const val NOTIFICATION_ID = 1
    }
}
