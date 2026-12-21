package com.cityofstars.uniapp.webview

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.net.http.SslError
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.view.ViewGroup
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient

private const val LOAD_TIMEOUT_MS = 30_000L

internal class WebViewSession(startUrl: String, hasNetwork: () -> Boolean) {
    private val load = WebViewLoad()
    private val startUrl = classifyWebViewUrl(startUrl)
    private val handler = Handler(Looper.getMainLooper())
    private val timeout = Runnable { fail(WebViewError.TIMEOUT) }
    private var webView: WebView? = null
    private var awaitingStart: WebViewUrl.Https? = null
    private var rendererGone = false
    val state: WebViewLoadState get() = load.state

    init {
        when (val url = this.startUrl) {
            is WebViewUrl.Rejected -> fail(url.error)
            is WebViewUrl.Https -> if (!hasNetwork()) fail(WebViewError.NO_NETWORK)
        }
    }

    fun attach(container: ViewGroup) {
        val url = startUrl as? WebViewUrl.Https ?: return
        if (state is WebViewLoadState.Error || webView != null) return
        val view = WebView(container.context)
        webView = view
        configure(view)
        container.addView(view, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        expectStart(url)
        view.loadUrl(url.value)
    }

    fun close() {
        cancelTimeout()
        val view = webView ?: return
        // Invalidate callbacks before stopping or detaching the view.
        webView = null
        awaitingStart = null
        if (!rendererGone) view.stopLoading()
        (view.parent as? ViewGroup)?.removeView(view)
        view.destroy()
    }

    @SuppressLint("SetJavaScriptEnabled") // Required by the hosted page. The container exposes no native bridge.
    @Suppress("DEPRECATION") // Explicitly disable the legacy file-URL settings.
    private fun configure(view: WebView) {
        view.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            mediaPlaybackRequiresUserGesture = true
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            allowFileAccess = false
            allowContentAccess = false
            allowFileAccessFromFileURLs = false
            allowUniversalAccessFromFileURLs = false
            javaScriptCanOpenWindowsAutomatically = false
            // Receive new-window requests so they can be rejected instead of opening in this view.
            setSupportMultipleWindows(true)
        }
        view.webViewClient = client
        view.webChromeClient = chromeClient
    }

    private fun isActive(view: WebView): Boolean = view === webView && state !is WebViewLoadState.Error

    private fun expectStart(url: WebViewUrl.Https) {
        awaitingStart = url
        start(url)
    }

    private fun start(url: WebViewUrl.Https) {
        load.start(url)
        cancelTimeout()
        handler.postDelayed(timeout, LOAD_TIMEOUT_MS)
    }

    private fun cancelTimeout() {
        handler.removeCallbacks(timeout)
    }

    private fun fail(kind: WebViewError) {
        load.fail(kind)
        cancelTimeout()
    }

    private val client = object : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            if (!request.isForMainFrame) return false
            if (!isActive(view)) return true
            return when (val url = classifyWebViewUrl(request.url.toString())) {
                is WebViewUrl.Rejected -> {
                    fail(url.error)
                    true
                }
                is WebViewUrl.Https -> {
                    val committed = view.url?.let { classifyWebViewUrl(it) as? WebViewUrl.Https }
                    val fragmentOnly = url.isFragmentChangeFrom(committed) || url.isFragmentChangeFrom(load.target)
                    if (!fragmentOnly) expectStart(url)
                    false
                }
            }
        }

        override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
            if (!isActive(view)) return
            when (val classified = classifyWebViewUrl(url)) {
                is WebViewUrl.Rejected -> {
                    fail(classified.error)
                    view.stopLoading()
                }
                is WebViewUrl.Https -> {
                    val expected = awaitingStart
                    awaitingStart = null
                    if (expected?.documentUrl != classified.documentUrl) start(classified)
                }
            }
        }

        override fun onPageFinished(view: WebView, url: String) {
            if (!isActive(view)) return
            load.finish(url)
            if (state == WebViewLoadState.Success) {
                awaitingStart = null
                cancelTimeout()
            }
        }

        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
            if (!isActive(view) || !request.isForMainFrame) return
            val url = request.url.toString()
            when (val classified = classifyWebViewUrl(url)) {
                is WebViewUrl.Rejected -> fail(classified.error)
                is WebViewUrl.Https -> if (load.isCurrent(url)) {
                    val kind = when (error.errorCode) {
                        ERROR_FAILED_SSL_HANDSHAKE -> WebViewError.SECURITY_ERROR
                        ERROR_TIMEOUT -> WebViewError.TIMEOUT
                        else -> WebViewError.LOAD_FAILED
                    }
                    fail(kind)
                }
            }
        }

        override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, response: WebResourceResponse) {
            if (isActive(view) && request.isForMainFrame && load.isCurrent(request.url.toString())) {
                fail(WebViewError.HTTP_ERROR)
            }
        }

        override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: SslError) {
            handler.cancel()
            // This callback has no main-frame flag. Match it to the pending main document.
            if (isActive(view) && state == WebViewLoadState.Loading && load.isCurrent(error.url)) {
                fail(WebViewError.SECURITY_ERROR)
            }
        }

        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            if (view === webView) {
                rendererGone = true
                fail(WebViewError.LOAD_FAILED)
                close()
            }
            return true
        }
    }

    private fun WebViewUrl.Https.isFragmentChangeFrom(other: WebViewUrl.Https?): Boolean =
        other != null && documentUrl == other.documentUrl && value != other.value

    private val chromeClient = object : WebChromeClient() {
        override fun onCreateWindow(view: WebView, isDialog: Boolean, isUserGesture: Boolean, resultMsg: Message): Boolean {
            if (isActive(view)) fail(WebViewError.INVALID_URL)
            return false
        }
    }
}
