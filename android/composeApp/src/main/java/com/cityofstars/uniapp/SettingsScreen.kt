package com.cityofstars.uniapp

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cityofstars.uniapp.shared.CredentialConfigService
import com.cityofstars.uniapp.shared.CredentialStatus
import com.cityofstars.uniapp.shared.PatValidationOutcome
import java.io.IOException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SettingsScreen(
    settings: HostSettings,
    credentials: CredentialConfigService,
    patSaveFlow: PatSaveFlow,
    onBack: () -> Unit,
) {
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
        Column(
            Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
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
            GitHubPatSettings(credentials, patSaveFlow)
        }
    }
}

@Composable
internal fun GitHubPatSettings(
    credentials: CredentialConfigService,
    patSaveFlow: PatSaveFlow,
    statusDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    val scope = rememberCoroutineScope()
    var draft by remember { mutableStateOf("") }
    var draftRevision by remember { mutableStateOf(0) }
    var latestSave by remember { mutableStateOf(0) }
    var hasPostSaveStatus by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<CredentialStatus?>(null) }
    var statusUnavailable by remember { mutableStateOf(false) }
    var feedback by remember { mutableStateOf<Int?>(null) }

    LaunchedEffect(credentials) {
        try {
            val storedStatus = withContext(statusDispatcher) { credentials.patStatus() }
            if (!hasPostSaveStatus) status = storedStatus
        } catch (_: IOException) {
            if (!hasPostSaveStatus) statusUnavailable = true
        }
    }
    when (val storedStatus = status) {
        CredentialStatus.NotConfigured -> Text(stringResource(R.string.github_pat_not_configured))
        is CredentialStatus.Configured -> Text(stringResource(R.string.github_pat_configured, storedStatus.masked))
        null -> Unit
    }
    if (statusUnavailable) Text(stringResource(R.string.github_pat_status_unavailable))
    OutlinedTextField(
        value = draft,
        onValueChange = {
            draft = it
            draftRevision++
            feedback = null
        },
        label = { Text(stringResource(R.string.github_pat_label)) },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        visualTransformation = PasswordVisualTransformation(),
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )
    feedback?.let { Text(stringResource(it)) }
    Button(enabled = draft.isNotBlank(), onClick = {
        val submittedRevision = draftRevision
        val submitted = draft
        val save = ++latestSave
        feedback = null
        scope.launch {
            try {
                val outcome = patSaveFlow.saveAndValidate(submitted) {
                    if (save == latestSave) {
                        if (submittedRevision == draftRevision) draft = ""
                        feedback = R.string.github_pat_validating
                        val storedStatus = try {
                            withContext(statusDispatcher) { credentials.patStatus() }
                        } catch (_: IOException) {
                            null
                        }
                        if (save == latestSave) {
                            hasPostSaveStatus = true
                            status = storedStatus
                            statusUnavailable = storedStatus == null
                        }
                    }
                }
                if (save == latestSave && outcome != PatValidationOutcome.STALE) {
                    feedback = when (outcome) {
                        PatValidationOutcome.VALID -> R.string.github_pat_valid
                        PatValidationOutcome.INVALID -> R.string.github_pat_invalid
                        PatValidationOutcome.INDETERMINATE -> R.string.github_pat_indeterminate
                        PatValidationOutcome.STALE -> null
                    }
                }
            } catch (_: IOException) {
                if (save == latestSave) feedback = R.string.github_pat_storage_unavailable
            }
        }
    }) { Text(stringResource(R.string.github_pat_save)) }
}
