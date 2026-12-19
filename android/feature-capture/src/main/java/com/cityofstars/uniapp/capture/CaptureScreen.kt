package com.cityofstars.uniapp.capture

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.Flow

@Composable
internal fun CaptureScreen(
    floatingMode: FloatingMode,
    pendingCount: Flow<Int?>,
    onBack: () -> Unit,
    onRecords: () -> Unit,
    onSettings: () -> Unit,
) {
    val context = LocalContext.current
    val permissions by floatingMode.permissions.collectAsStateWithLifecycle()
    val running by floatingMode.running.collectAsStateWithLifecycle()
    val count by pendingCount.collectAsStateWithLifecycle(initialValue = null)
    var guidance by rememberSaveable { mutableStateOf<CapturePermission?>(null) }
    var settingsUnavailable by rememberSaveable { mutableStateOf(false) }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        floatingMode.refresh()
    }

    Scaffold { padding ->
        Column(
            Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(stringResource(R.string.capture_title), style = MaterialTheme.typography.headlineLarge)
            val switchLabel = stringResource(R.string.capture_floating_mode)
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(switchLabel)
                Switch(
                    checked = running && permissions.firstMissing == null,
                    onCheckedChange = { enabled ->
                        if (enabled) {
                            guidance = floatingMode.enable()
                            settingsUnavailable = false
                        } else {
                            floatingMode.disable()
                        }
                    },
                    modifier = Modifier.semantics { contentDescription = switchLabel },
                )
            }

            Text(stringResource(R.string.capture_accessibility_status, permissionStatus(permissions.accessibility)))
            Text(stringResource(R.string.capture_overlay_status, permissionStatus(permissions.overlay)))
            if (settingsUnavailable) Text(stringResource(R.string.capture_settings_unavailable))
            Button(onClick = onRecords) { Text(stringResource(R.string.capture_records)) }
            count?.let { Text(stringResource(R.string.capture_record_count, it)) }
            TextButton(onClick = onSettings) { Text(stringResource(R.string.capture_host_settings)) }
            Button(onClick = onBack) { Text(stringResource(R.string.capture_back)) }
        }
    }
    guidance?.let { permission ->
        AlertDialog(
            onDismissRequest = { guidance = null },
            text = {
                val explanation = when (permission) {
                    CapturePermission.ACCESSIBILITY -> R.string.capture_enable_accessibility
                    CapturePermission.OVERLAY -> R.string.capture_enable_overlay
                }
                Text(stringResource(explanation))
            },
            confirmButton = {
                TextButton(onClick = {
                    guidance = null
                    settingsUnavailable = !openPermissionSettings(context, permission)
                }) { Text(stringResource(R.string.capture_open_settings)) }
            },
            dismissButton = {
                TextButton(onClick = { guidance = null }) { Text(stringResource(R.string.capture_cancel)) }
            },
        )
    }
}

@Composable
private fun permissionStatus(granted: Boolean): String =
    stringResource(if (granted) R.string.capture_permission_ready else R.string.capture_permission_missing)

private fun openPermissionSettings(context: Context, permission: CapturePermission): Boolean {
    val intent = when (permission) {
        CapturePermission.ACCESSIBILITY -> Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
        CapturePermission.OVERLAY -> Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.fromParts("package", context.packageName, null),
        )
    }
    return try {
        context.startActivity(intent)
        true
    } catch (_: ActivityNotFoundException) {
        false
    } catch (_: SecurityException) {
        false
    }
}
