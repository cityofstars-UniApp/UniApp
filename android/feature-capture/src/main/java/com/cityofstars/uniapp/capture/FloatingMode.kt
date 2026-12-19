package com.cityofstars.uniapp.capture

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal enum class CapturePermission { ACCESSIBILITY, OVERLAY }

internal data class CapturePermissions(val accessibility: Boolean, val overlay: Boolean) {
    val firstMissing: CapturePermission?
        get() = when {
            !accessibility -> CapturePermission.ACCESSIBILITY
            !overlay -> CapturePermission.OVERLAY
            else -> null
        }
}

internal class FloatingMode(
    private val readPermissions: () -> CapturePermissions,
    private val startService: () -> Unit,
    private val stopService: () -> Unit,
) {
    private val runningState = MutableStateFlow(false)
    val running = runningState.asStateFlow()
    private val permissionState = MutableStateFlow(readPermissions())
    val permissions = permissionState.asStateFlow()

    // Commands and Android service callbacks run on the main thread.
    private var starting = false
    private var stopping = false

    fun refresh(): CapturePermissions {
        val current = readPermissions()
        permissionState.value = current
        if (current.firstMissing != null) disable()
        return current
    }

    fun enable(): CapturePermission? {
        val missing = refresh().firstMissing
        if (missing != null) return missing
        if (!starting && !stopping && !running.value) {
            starting = true
            try {
                startService()
            } catch (_: SecurityException) {
                starting = false
            } catch (_: IllegalStateException) {
                starting = false
            }
        }
        return null
    }

    fun disable() {
        if (stopping || (!starting && !running.value)) return
        stopping = running.value
        starting = false
        stopService()
    }

    fun serviceStarted() {
        starting = false
        runningState.value = true
    }

    fun serviceStopped() {
        starting = false
        stopping = false
        runningState.value = false
    }
}
