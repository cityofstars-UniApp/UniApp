package com.cityofstars.uniapp.capture.records

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.cityofstars.uniapp.capture.R
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first

@Composable
internal fun TrashScreen(records: RecordRepository, retentionDays: Flow<Int>, onBack: () -> Unit) {
    val actions = rememberRecordActions()
    val purgeError = stringResource(R.string.capture_records_error)
    val days by produceState<Int?>(null, records, retentionDays) {
        val retention = retentionDays.first()
        try {
            records.purgeExpired(retention)
        } catch (_: RecordException) {
            actions.showFeedback(purgeError)
        }
        value = retention
    }
    val retention = days
    val result = if (retention != null) observeRecords(records.trash).value else null
    val trash = result?.getOrNull().orEmpty()
    var confirmingClear by rememberSaveable { mutableStateOf(false) }
    var deletingId by rememberSaveable { mutableStateOf<String?>(null) }

    Scaffold(
        topBar = {
            RecordsTopBar(stringResource(R.string.capture_trash_title), onBack) {
                TextButton(
                    onClick = { confirmingClear = true },
                    enabled = trash.isNotEmpty() && !actions.busy,
                ) { Text(stringResource(R.string.capture_clear_trash)) }
            }
        },
        snackbarHost = { SnackbarHost(actions.snackbar) },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            retention?.let {
                Text(
                    pluralStringResource(R.plurals.capture_retention_note, it, it),
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
            when {
                result?.isFailure == true -> CenterMessage(R.string.capture_records_error, Modifier.fillMaxSize())
                result == null -> Unit
                trash.isEmpty() -> CenterMessage(R.string.capture_trash_empty, Modifier.fillMaxSize())
                else -> LazyColumn {
                    items(trash, key = { it.id }) { record ->
                        TrashRow(
                            record, !actions.busy,
                            onRestore = { actions.run { records.restore(record.id) } },
                            onDelete = { deletingId = record.id },
                        )
                    }
                }
            }
        }
    }
    if (confirmingClear) {
        TrashConfirmation(
            R.string.capture_confirm_clear, R.string.capture_confirm_clear_action,
            onDismiss = { confirmingClear = false },
            onConfirm = {
                confirmingClear = false
                actions.run { records.clearTrash() }
            },
        )
    }
    deletingId?.let { id ->
        TrashConfirmation(
            R.string.capture_confirm_permanent, R.string.capture_record_delete,
            onDismiss = { deletingId = null },
            onConfirm = {
                deletingId = null
                actions.run { records.deletePermanently(id) }
            },
        )
    }
}

@Composable
private fun TrashRow(record: Record, enabled: Boolean, onRestore: () -> Unit, onDelete: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(record.sentence, style = MaterialTheme.typography.bodyLarge)
        Text(
            stringResource(R.string.capture_trash_summary, formatRecordTime(checkNotNull(record.trashedAt), "MM-dd")),
            style = MaterialTheme.typography.bodySmall,
        )
        Row {
            TextButton(enabled = enabled, onClick = onRestore) { Text(stringResource(R.string.capture_restore)) }
            TextButton(enabled = enabled, onClick = onDelete) { Text(stringResource(R.string.capture_permanent_delete)) }
        }
    }
}

@Composable
private fun TrashConfirmation(message: Int, confirm: Int, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        text = { Text(stringResource(message)) },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.capture_cancel)) } },
        confirmButton = { TextButton(onClick = onConfirm) { Text(stringResource(confirm)) } },
    )
}
