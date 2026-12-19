package com.cityofstars.uniapp

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.io.IOException
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SettingsScreen(settings: HostSettings, onBack: () -> Unit) {
    val days by settings.retentionDays.collectAsStateWithLifecycle(initialValue = null)
    val scope = rememberCoroutineScope()
    var draft by rememberSaveable { mutableStateOf<String?>(null) }
    var feedback by rememberSaveable { mutableStateOf<Int?>(null) }
    var saving by remember { mutableStateOf(false) }
    val value = draft ?: days?.toString().orEmpty()

    Scaffold(topBar = {
        TopAppBar(
            title = { Text(stringResource(R.string.settings_title)) },
            navigationIcon = { TextButton(onClick = onBack) { Text(stringResource(R.string.settings_back)) } },
        )
    }) { padding ->
        Column(Modifier.padding(padding).padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            OutlinedTextField(
                value = value,
                onValueChange = {
                    draft = it
                    feedback = null
                },
                label = { Text(stringResource(R.string.retention_days)) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                isError = feedback == R.string.retention_invalid,
                singleLine = true,
                enabled = days != null && !saving,
                modifier = Modifier.fillMaxWidth(),
            )
            feedback?.let { Text(stringResource(it)) }
            Button(enabled = days != null && !saving, onClick = {
                saving = true
                scope.launch {
                    try {
                        feedback = if (settings.saveRetentionDays(value)) {
                            R.string.retention_saved
                        } else {
                            R.string.retention_invalid
                        }
                    } catch (_: IOException) {
                        feedback = R.string.retention_save_failed
                    } finally {
                        saving = false
                    }
                }
            }) { Text(stringResource(R.string.settings_save)) }
        }
    }
}
