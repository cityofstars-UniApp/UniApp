package com.cityofstars.uniapp.capture.records

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.cityofstars.uniapp.capture.R

@Composable
internal fun RecordDetailScreen(
    id: String,
    records: RecordRepository,
    screenshots: ScreenshotStore,
    onBack: () -> Unit,
) {
    val result = key(id) { observeRecords(remember(records, id) { records.pendingRecord(id) }).value }
    val record = result?.getOrNull()
    var left by remember(id) { mutableStateOf(false) }
    val leave: () -> Unit = {
        if (!left) {
            left = true
            onBack()
        }
    }
    val actions = rememberRecordActions()
    LaunchedEffect(id, result) {
        if (result?.isSuccess == true && record == null) leave()
    }
    Scaffold(
        topBar = { RecordsTopBar(stringResource(R.string.capture_record_detail), leave) },
        snackbarHost = { SnackbarHost(actions.snackbar) },
    ) { padding ->
        val modifier = Modifier.padding(padding).fillMaxSize()
        if (record != null) {
            RecordEditor(record, records, screenshots, actions, leave, modifier)
        } else if (result?.isFailure == true) {
            CenterMessage(R.string.capture_records_error, modifier)
        }
    }
}

@Composable
private fun RecordEditor(
    record: Record,
    records: RecordRepository,
    screenshots: ScreenshotStore,
    actions: RecordActions,
    onDone: () -> Unit,
    modifier: Modifier,
) {
    val context = LocalContext.current
    var draft by rememberSaveable(record.id) { mutableStateOf(record.sentence) }
    var blankError by rememberSaveable(record.id) { mutableStateOf(false) }
    val showBlankError: () -> Unit = { blankError = true }
    var viewingImage by rememberSaveable(record.id) { mutableStateOf(false) }
    val bitmap by rememberScreenshot(screenshots, record.screenshotPath)
    val copied = stringResource(R.string.capture_record_copied)
    val clipboardLabel = stringResource(R.string.capture_record_sentence)
    Column(
        modifier.verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        bitmap?.let {
            Image(
                it.asImageBitmap(),
                contentDescription = stringResource(R.string.capture_view_image),
                modifier = Modifier.fillMaxWidth().heightIn(max = 240.dp).clickable { viewingImage = true },
            )
        }
        OutlinedTextField(
            value = draft,
            onValueChange = {
                draft = it
                blankError = false
            },
            label = { Text(stringResource(R.string.capture_record_sentence)) },
            modifier = Modifier.fillMaxWidth(),
            enabled = !actions.busy,
            isError = blankError,
            supportingText = if (blankError) {
                { Text(stringResource(R.string.capture_record_invalid_sentence)) }
            } else null,
        )
        val source = if (record.sourceLabel.isBlank()) record.sourcePackage
            else stringResource(R.string.capture_source_with_package, record.sourceLabel, record.sourcePackage)
        Text(stringResource(R.string.capture_record_source, source))
        Text(stringResource(R.string.capture_record_time, formatRecordTime(record.capturedAt, "yyyy-MM-dd HH:mm")))
        TextButton(onClick = {
            context.getSystemService(ClipboardManager::class.java)
                .setPrimaryClip(ClipData.newPlainText(clipboardLabel, record.sentence))
            actions.showFeedback(copied)
        }) { Text(stringResource(R.string.capture_record_copy)) }
        Row(
            Modifier.toggleable(
                value = record.markedForPush,
                enabled = !actions.busy,
                role = Role.Checkbox,
                onValueChange = { marked -> actions.run { records.markForPush(record.id, marked) } },
            ).padding(vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Checkbox(checked = record.markedForPush, onCheckedChange = null)
            Text(stringResource(R.string.capture_mark_for_push))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(enabled = !actions.busy, onClick = {
                val sentence = draft
                actions.run(onInvalid = showBlankError.takeIf { sentence.isBlank() }) {
                    records.updateSentence(record.id, sentence)
                    onDone()
                }
            }) { Text(stringResource(R.string.capture_record_save)) }
            TextButton(enabled = !actions.busy, onClick = {
                actions.run {
                    records.trash(record.id)
                    onDone()
                }
            }) { Text(stringResource(R.string.capture_record_delete)) }
        }
    }
    if (viewingImage) bitmap?.let { FullImageViewer(it) { viewingImage = false } }
}
