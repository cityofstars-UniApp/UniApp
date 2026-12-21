package com.cityofstars.uniapp.webview

import android.widget.FrameLayout
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.cityofstars.uniapp.shared.SubAppEntry

@Composable
fun WebViewScreen(entry: SubAppEntry, startUrl: String, hasNetwork: () -> Boolean, onBack: () -> Unit) {
    var attempt by remember { mutableIntStateOf(0) }
    val session = remember(startUrl, hasNetwork, attempt) {
        WebViewSession(startUrl, hasNetwork)
    }
    val state = session.state
    Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(onClick = onBack) { Text(stringResource(R.string.webview_back)) }
            Text(entry.displayName, style = MaterialTheme.typography.titleLarge)
        }
        if (state is WebViewLoadState.Error) {
            Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(state.kind.message()))
                Button(onClick = { attempt++ }) { Text(stringResource(R.string.webview_retry)) }
            }
        } else {
            Box(Modifier.fillMaxSize()) {
                key(session) {
                    AndroidView(
                        factory = { FrameLayout(it).also(session::attach) },
                        modifier = Modifier.fillMaxSize(),
                        onRelease = { session.close() },
                    )
                }
                if (state == WebViewLoadState.Loading) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                }
            }
        }
    }
}

private fun WebViewError.message(): Int = when (this) {
    WebViewError.INVALID_URL -> R.string.webview_invalid_url
    WebViewError.UNSUPPORTED_HTTP -> R.string.webview_unsupported_http
    WebViewError.NO_NETWORK -> R.string.webview_no_network
    WebViewError.HTTP_ERROR -> R.string.webview_http_error
    WebViewError.LOAD_FAILED -> R.string.webview_load_failed
    WebViewError.SECURITY_ERROR -> R.string.webview_security_error
    WebViewError.TIMEOUT -> R.string.webview_timeout
}
