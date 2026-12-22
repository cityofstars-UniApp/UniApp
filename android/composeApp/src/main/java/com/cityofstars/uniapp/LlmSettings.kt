package com.cityofstars.uniapp

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cityofstars.uniapp.llm.LlmCatalog
import com.cityofstars.uniapp.llm.LlmCatalogResult
import com.cityofstars.uniapp.llm.LlmKeyStatus
import com.cityofstars.uniapp.shared.CredentialConfigService
import com.cityofstars.uniapp.shared.CredentialStatus
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun LlmSettings(
    settings: HostSettings,
    credentials: CredentialConfigService,
    keyFlow: LlmKeySaveFlow,
    catalog: LlmCatalog,
) {
    Text(stringResource(R.string.llm_provider_help))
    LlmKeySettings(credentials, keyFlow)

    val scope = rememberCoroutineScope()
    val storedModel by settings.llmModel.collectAsStateWithLifecycle(initialValue = HostSettings.DEFAULT_LLM_MODEL)
    val storedPrompt by settings.llmSystemPrompt.collectAsStateWithLifecycle(initialValue = null)
    var catalogResult by remember { mutableStateOf<LlmCatalogResult?>(null) }
    var catalogRevision by remember { mutableIntStateOf(0) }
    var menuOpen by remember { mutableStateOf(false) }
    var promptDraft by rememberSaveable { mutableStateOf<String?>(null) }
    var writing by remember { mutableStateOf(false) }
    var feedback by remember { mutableStateOf<Int?>(null) }

    LaunchedEffect(catalog, catalogRevision) {
        catalogResult = null
        catalogResult = catalog.load()
    }
    val models = (catalogResult as? LlmCatalogResult.Models)?.models.orEmpty()
    val modelName = models.firstOrNull { it.id == storedModel }?.name
        ?: if (storedModel == HostSettings.DEFAULT_LLM_MODEL) stringResource(R.string.llm_default_model) else storedModel
    Text(stringResource(R.string.llm_current_model, modelName, storedModel))

    fun write(successMessage: Int, update: suspend () -> Unit) {
        writing = true
        feedback = null
        scope.launch {
            try {
                update()
                feedback = successMessage
            } catch (_: IOException) {
                feedback = R.string.llm_settings_save_failed
            } finally {
                writing = false
            }
        }
    }

    when (catalogResult) {
        null -> Text(stringResource(R.string.llm_models_loading))
        is LlmCatalogResult.Failed -> Text(stringResource(R.string.llm_models_unavailable))
        is LlmCatalogResult.Models -> if (models.isEmpty()) Text(stringResource(R.string.llm_models_empty))
    }
    Box {
        Button(enabled = models.isNotEmpty() && !writing, onClick = { menuOpen = true }) {
            Text(stringResource(R.string.llm_choose_model))
        }
        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
            models.forEach { model ->
                DropdownMenuItem(text = { Text(model.name) }, onClick = {
                    menuOpen = false
                    write(R.string.llm_model_saved) { settings.saveLlmModel(model.id) }
                })
            }
        }
    }
    TextButton(enabled = catalogResult != null, onClick = { catalogRevision++ }) {
        Text(stringResource(R.string.llm_reload_models))
    }

    val prompt = promptDraft ?: storedPrompt.orEmpty()
    OutlinedTextField(
        value = prompt,
        onValueChange = { promptDraft = it },
        label = { Text(stringResource(R.string.llm_system_prompt)) },
        minLines = 3,
        maxLines = 6,
        enabled = storedPrompt != null && !writing,
        modifier = Modifier.fillMaxWidth(),
    )
    Button(enabled = storedPrompt != null && !writing, onClick = {
        write(R.string.llm_prompt_saved) { settings.saveLlmPrompt(prompt) }
    }) { Text(stringResource(R.string.llm_save_prompt)) }
    TextButton(enabled = storedPrompt != null && !writing, onClick = {
        write(R.string.llm_prompt_restored) {
            settings.restoreLlmPrompt()
            promptDraft = HostSettings.DEFAULT_LLM_PROMPT
        }
    }) { Text(stringResource(R.string.llm_restore_prompt)) }
    feedback?.let { Text(stringResource(it)) }
}

@Composable
private fun LlmKeySettings(credentials: CredentialConfigService, keyFlow: LlmKeySaveFlow) {
    val scope = rememberCoroutineScope()
    var draft by remember { mutableStateOf("") }
    var draftRevision by remember { mutableIntStateOf(0) }
    var revision by remember { mutableIntStateOf(0) }
    var status by remember { mutableStateOf<CredentialStatus?>(null) }
    var feedback by remember { mutableStateOf<Int?>(null) }

    suspend fun refresh(owner: Int) {
        try {
            val updated = withContext(Dispatchers.IO) { credentials.status() }
            if (revision == owner) status = updated
        } catch (_: IOException) {
            if (revision == owner) {
                status = null
                feedback = R.string.llm_key_storage_unavailable
            }
        }
    }

    LaunchedEffect(credentials) { refresh(0) }
    when (val current = status) {
        CredentialStatus.NotConfigured -> Text(stringResource(R.string.llm_key_not_configured))
        is CredentialStatus.Configured -> Text(stringResource(R.string.llm_key_configured, current.masked))
        null -> Unit
    }
    OutlinedTextField(
        value = draft,
        onValueChange = {
            draft = it
            draftRevision++
        },
        label = { Text(stringResource(R.string.llm_key_label)) },
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )
    Button(enabled = draft.isNotBlank(), onClick = {
        val owner = ++revision
        val submitted = draft
        val submittedRevision = draftRevision
        feedback = null
        scope.launch {
            try {
                val result = keyFlow.saveAndValidate(submitted) {
                    if (owner == revision) {
                        if (submittedRevision == draftRevision) draft = ""
                        feedback = R.string.llm_key_validating
                        refresh(owner)
                    }
                }
                if (owner == revision && result != null && feedback != R.string.llm_key_storage_unavailable) {
                    feedback = when (result) {
                        LlmKeyStatus.VALID -> R.string.llm_key_valid
                        LlmKeyStatus.INVALID -> R.string.llm_key_invalid
                        LlmKeyStatus.NOT_ENTITLED -> R.string.llm_key_not_entitled
                        LlmKeyStatus.INDETERMINATE -> R.string.llm_key_indeterminate
                    }
                }
            } catch (_: IOException) {
                if (owner == revision) feedback = R.string.llm_key_storage_unavailable
            }
        }
    }) { Text(stringResource(R.string.llm_key_save)) }
    TextButton(enabled = status is CredentialStatus.Configured, onClick = {
        val owner = ++revision
        feedback = null
        scope.launch {
            try {
                if (keyFlow.remove() && owner == revision) {
                    feedback = R.string.llm_key_removed
                    refresh(owner)
                }
            } catch (_: IOException) {
                if (owner == revision) feedback = R.string.llm_key_storage_unavailable
            }
        }
    }) { Text(stringResource(R.string.llm_key_remove)) }
    feedback?.let { Text(stringResource(it)) }
}
