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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.cityofstars.uniapp.capture.R

@Composable
internal fun RecordsScreen(
    records: RecordRepository,
    screenshots: ScreenshotStore,
    onBack: () -> Unit,
    onTrash: () -> Unit,
    onDetail: (String) -> Unit,
) {
    val result by observeRecords(records.pending)
    val pending = result?.getOrNull().orEmpty()
    val actions = rememberRecordActions()
    var imagePath by rememberSaveable { mutableStateOf<String?>(null) }

    Scaffold(
        topBar = {
            RecordsTopBar(stringResource(R.string.capture_records), onBack) {
                TextButton(onClick = onTrash) { Text(stringResource(R.string.capture_trash_title)) }
            }
        },
        snackbarHost = { SnackbarHost(actions.snackbar) },
        bottomBar = {
            if (pending.isNotEmpty()) {
                val allMarked = pending.all { it.markedForPush }
                BottomAppBar {
                    Text(
                        stringResource(R.string.capture_marked_count, pending.count { it.markedForPush }),
                        modifier = Modifier.weight(1f).padding(horizontal = 16.dp),
                    )
                    TextButton(
                        enabled = !actions.busy,
                        onClick = { actions.run { records.setAllMarked(!allMarked) } },
                    ) {
                        Text(stringResource(if (allMarked) R.string.capture_clear_marks else R.string.capture_select_all))
                    }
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
                        markingEnabled = !actions.busy,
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
            Modifier.weight(1f).clickable(onClick = onDetail).padding(8.dp),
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
        TextButton(onClick = onImage) { Text(stringResource(R.string.capture_view_image)) }
    }
}

@Composable
internal fun CenterMessage(message: Int, modifier: Modifier) {
    Box(modifier, contentAlignment = Alignment.Center) { Text(stringResource(message)) }
}
