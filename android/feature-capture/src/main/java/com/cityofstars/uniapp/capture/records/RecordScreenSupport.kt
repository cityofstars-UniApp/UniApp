package com.cityofstars.uniapp.capture.records

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cityofstars.uniapp.capture.R
import java.io.IOException
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun RecordsTopBar(title: String, onBack: () -> Unit, action: @Composable () -> Unit = {}) {
    TopAppBar(
        title = { Text(title) },
        navigationIcon = { TextButton(onClick = onBack) { Text(stringResource(R.string.capture_back)) } },
        actions = { action() },
    )
}

internal class RecordActions(
    private val launch: (suspend () -> Unit) -> Unit,
    private val failureMessage: (RecordException) -> String,
    val snackbar: SnackbarHostState,
) {
    var busy by mutableStateOf(false)
        private set

    fun run(onInvalid: (() -> Unit)? = null, action: suspend () -> Unit) {
        if (busy) return
        busy = true
        launch {
            try {
                action()
            } catch (failure: RecordException) {
                if (failure.code == RecordErrorCode.E1006 && onInvalid != null) onInvalid()
                else showFeedback(failureMessage(failure))
            } finally {
                busy = false
            }
        }
    }

    fun showFeedback(message: String) {
        snackbar.currentSnackbarData?.dismiss()
        launch { snackbar.showSnackbar(message) }
    }
}

@Composable
internal fun rememberRecordActions(): RecordActions {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    return remember(scope, context) {
        RecordActions(
            launch = { scope.launch { it() } },
            failureMessage = { failure ->
                val resource = if (failure.code == RecordErrorCode.E1006) R.string.capture_record_unavailable
                    else R.string.capture_records_error
                context.getString(resource)
            },
            snackbar = SnackbarHostState(),
        )
    }
}

@Composable
internal fun <T> observeRecords(flow: Flow<T>): State<Result<T>?> {
    val results = remember(flow) {
        flow.map { Result.success(it) }.catch { emit(Result.failure(it)) }
    }
    return results.collectAsStateWithLifecycle(initialValue = null)
}

@Composable
internal fun rememberScreenshot(store: ScreenshotStore, path: String?): State<Bitmap?> =
    produceState<Bitmap?>(null, store, path) {
        value = null
        if (path != null) value = withContext(Dispatchers.IO) {
            try {
                store.load(path)
            } catch (_: IllegalArgumentException) {
                null
            } catch (_: IOException) {
                null
            }
        }
    }

@Composable
internal fun FullImageViewer(bitmap: Bitmap, onDismiss: () -> Unit) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
            Image(
                bitmap.asImageBitmap(),
                contentDescription = stringResource(R.string.capture_full_image),
                modifier = Modifier.fillMaxSize().clickable(onClick = onDismiss),
                contentScale = ContentScale.Fit,
            )
        }
    }
}

internal val Record.displaySource: String get() = sourceLabel.ifBlank { sourcePackage }

internal fun formatRecordTime(millis: Long, pattern: String): String =
    DateTimeFormatter.ofPattern(pattern, Locale.US)
        .withZone(ZoneId.systemDefault())
        .format(Instant.ofEpochMilli(millis))
