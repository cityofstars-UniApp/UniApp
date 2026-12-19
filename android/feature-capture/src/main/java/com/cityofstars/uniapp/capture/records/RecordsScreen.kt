package com.cityofstars.uniapp.capture.records

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.BottomAppBar
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cityofstars.uniapp.capture.R
import com.cityofstars.uniapp.capture.push.PushError
import com.cityofstars.uniapp.capture.push.PushService

@Composable
internal fun RecordsScreen(
    records: RecordRepository,
    screenshots: ScreenshotStore,
    push: PushService,
    onBack: () -> Unit,
    onTrash: () -> Unit,
    onDetail: (String) -> Unit,
) {
    val result by observeRecords(records.pending)
    val pending = result?.getOrNull().orEmpty()
    val actions = rememberRecordActions()
    val pushing by push.pushing.collectAsStateWithLifecycle()
    val canEditMarks = !actions.busy && !pushing
    val markedCount = pending.count { it.markedForPush }
    val resources = LocalContext.current.resources
    var imagePath by rememberSaveable { mutableStateOf<String?>(null) }

    Scaffold(
        topBar = {
            RecordsTopBar(stringResource(R.string.capture_records), onBack) {
                TextButton(onClick = onTrash, enabled = !pushing) {
                    Text(stringResource(R.string.capture_trash_title))
                }
            }
        },
        snackbarHost = { SnackbarHost(actions.snackbar) },
        bottomBar = {
            if (pending.isNotEmpty()) {
                val allMarked = pending.all { it.markedForPush }
                BottomAppBar {
                    Text(
                        stringResource(R.string.capture_marked_count, markedCount),
                        modifier = Modifier.weight(1f).padding(horizontal = 16.dp),
                    )
                    TextButton(
                        enabled = canEditMarks,
                        onClick = { actions.run { records.setAllMarked(!allMarked) } },
                    ) {
                        Text(stringResource(if (allMarked) R.string.capture_clear_marks else R.string.capture_select_all))
                    }
                    TextButton(
                        enabled = canEditMarks && markedCount > 0,
                        onClick = {
                            actions.run {
                                val results = push.pushAll()
                                if (results.isNotEmpty()) {
                                    val error = results.firstOrNull { !it.success }?.errorCode
                                    val message = when (error) {
                                        PushError.E1004 -> resources.getString(R.string.capture_push_cleanup_error)
                                        PushError.E2001 -> resources.getString(R.string.capture_push_network_error)
                                        PushError.E2002 -> resources.getString(R.string.capture_push_rate_limit)
                                        PushError.E2003 -> resources.getString(R.string.capture_push_credentials_error)
                                        PushError.E2004 -> resources.getString(R.string.capture_push_error)
                                        null -> resources.getQuantityString(
                                            R.plurals.capture_push_success, results.size, results.size,
                                        )
                                    }
                                    actions.showFeedback(message)
                                }
                            }
                        },
                    ) { Text(stringResource(R.string.capture_push)) }
                }
            }
        },
    ) { padding ->
        val modifier = Modifier.padding(padding).fillMaxSize()
        when {
            result?.isFailure == true -> CenterMessage(R.string.capture_records_error, modifier)
            result == null -> Unit
            pending.isEmpty() -> CenterMessage(R.string.capture_records_empty, modifier)
            else -> LazyColumn(modifier) {
                items(pending, key = { it.id }) { record ->
                    RecordRow(
                        record = record,
                        markingEnabled = canEditMarks,
                        viewingEnabled = !pushing,
                        onDetail = { onDetail(record.id) },
                        onMark = { marked -> actions.run { records.markForPush(record.id, marked) } },
                        onImage = { imagePath = record.screenshotPath },
                    )
                }
            }
        }
    }
    imagePath?.let { path ->
        val bitmap by rememberScreenshot(screenshots, path)
        bitmap?.let { FullImageViewer(it) { imagePath = null } }
    }
}

@Composable
private fun RecordRow(
    record: Record,
    markingEnabled: Boolean,
    viewingEnabled: Boolean,
    onDetail: () -> Unit,
    onMark: (Boolean) -> Unit,
    onImage: () -> Unit,
) {
    val markLabel = stringResource(R.string.capture_record_mark, record.sentence)
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(
            checked = record.markedForPush,
            onCheckedChange = onMark,
            enabled = markingEnabled,
            modifier = Modifier.semantics { contentDescription = markLabel },
        )
        Column(
            Modifier.weight(1f).clickable(enabled = viewingEnabled, onClick = onDetail).padding(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(record.sentence, style = MaterialTheme.typography.bodyLarge)
            Text(
                stringResource(
                    R.string.capture_record_summary, record.displaySource,
                    formatRecordTime(record.capturedAt, "MM-dd HH:mm"),
                ),
                style = MaterialTheme.typography.bodySmall,
            )
        }
        TextButton(onClick = onImage, enabled = viewingEnabled) { Text(stringResource(R.string.capture_view_image)) }
    }
}

@Composable
internal fun CenterMessage(message: Int, modifier: Modifier) {
    Box(modifier, contentAlignment = Alignment.Center) { Text(stringResource(message)) }
}
