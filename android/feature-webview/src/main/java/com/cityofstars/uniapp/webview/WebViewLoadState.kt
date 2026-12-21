package com.cityofstars.uniapp.webview

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

internal enum class WebViewError {
    INVALID_URL,
    UNSUPPORTED_HTTP,
    NO_NETWORK,
    HTTP_ERROR,
    LOAD_FAILED,
    SECURITY_ERROR,
    TIMEOUT,
}

internal sealed interface WebViewLoadState {
    data object Loading : WebViewLoadState
    data object Success : WebViewLoadState
    data class Error(val kind: WebViewError) : WebViewLoadState
}

internal class WebViewLoad {
    var state: WebViewLoadState by mutableStateOf(WebViewLoadState.Loading)
        private set

    var target: WebViewUrl.Https? = null
        private set

    fun start(url: WebViewUrl.Https) {
        if (state is WebViewLoadState.Error) return
        target = url
        state = WebViewLoadState.Loading
    }

    fun isCurrent(url: String): Boolean {
        val candidate = classifyWebViewUrl(url) as? WebViewUrl.Https ?: return false
        return candidate.documentUrl == target?.documentUrl
    }

    fun finish(url: String) {
        if (state == WebViewLoadState.Loading && isCurrent(url)) state = WebViewLoadState.Success
    }

    fun fail(kind: WebViewError) {
        if (state !is WebViewLoadState.Error) state = WebViewLoadState.Error(kind)
    }
}
