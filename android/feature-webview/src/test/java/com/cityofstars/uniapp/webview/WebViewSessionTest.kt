package com.cityofstars.uniapp.webview

import android.net.Uri
import android.net.http.SslCertificate
import android.net.http.SslError
import android.os.Looper
import android.os.Message
import android.webkit.SslErrorHandler
import android.webkit.TestWebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.util.ReflectionHelpers
import java.time.Duration
import java.util.Date

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class WebViewSessionTest {
    private val container = FrameLayout(RuntimeEnvironment.getApplication())
    private var session: WebViewSession? = null

    @After
    fun closeSession() {
        session?.close()
    }

    @Test
    fun rejectsInvalidHttpAndOfflineWithoutCreatingAView() {
        val cases = listOf(
            Triple("file:///page", true, WebViewError.INVALID_URL),
            Triple("http://example.com/", true, WebViewError.UNSUPPORTED_HTTP),
            Triple(START, false, WebViewError.NO_NETWORK),
        )
        for ((address, online, error) in cases) {
            val attempt = WebViewSession(address) { online }
            attempt.attach(container)
            assertEquals(0, container.childCount)
            assertEquals(WebViewLoadState.Error(error), attempt.state)
            attempt.close()
        }
    }

    @Test
    @Suppress("DEPRECATION")
    fun appliesWebViewSecuritySettings() {
        val view = open()
        with(view.settings) {
            assertEquals(WebSettings.MIXED_CONTENT_NEVER_ALLOW, mixedContentMode)
            assertFalse(allowFileAccess)
            assertFalse(allowContentAccess)
            assertFalse(allowFileAccessFromFileURLs)
            assertFalse(allowUniversalAccessFromFileURLs)
            assertFalse(javaScriptCanOpenWindowsAutomatically)
            assertTrue(supportMultipleWindows())
            assertTrue(javaScriptEnabled)
            assertTrue(domStorageEnabled)
            assertTrue(mediaPlaybackRequiresUserGesture)
        }
    }

    @Test
    fun navigationGetsNewDeadlineAndFragmentDoesNotResetIt() {
        val view = open()
        val client = view.webViewClient
        advanceTime(20)
        val next = "https://other.test/page"
        assertFalse(client.shouldOverrideUrlLoading(view, request(next)))
        client.onPageStarted(view, next, null)
        advanceTime(29)
        assertEquals(WebViewLoadState.Loading, session?.state)
        assertFalse(client.shouldOverrideUrlLoading(view, request("$next#section")))
        client.onPageFinished(view, START)
        advanceTime(1)
        assertEquals(WebViewLoadState.Error(WebViewError.TIMEOUT), session?.state)
        client.onPageFinished(view, next)
        assertEquals(WebViewLoadState.Error(WebViewError.TIMEOUT), session?.state)
    }

    @Test
    fun fragmentOnCommittedPageKeepsPendingNavigationAndItsDeadline() {
        val view = open()
        val client = view.webViewClient
        client.onPageFinished(view, START)
        assertEquals(START, view.url)
        val next = "https://other.test/page"
        assertFalse(client.shouldOverrideUrlLoading(view, request(next)))
        client.onPageStarted(view, next, null)
        advanceTime(29)

        assertFalse(client.shouldOverrideUrlLoading(view, request("${START}#section")))
        assertEquals(WebViewLoadState.Loading, session?.state)
        client.onPageFinished(view, next)
        advanceTime(31)
        assertEquals(WebViewLoadState.Success, session?.state)
    }

    @Test
    fun fragmentOnCommittedPageDoesNotExtendPendingNavigationDeadline() {
        val view = open()
        val client = view.webViewClient
        client.onPageFinished(view, START)
        val next = "https://other.test/page"
        assertFalse(client.shouldOverrideUrlLoading(view, request(next)))
        client.onPageStarted(view, next, null)
        advanceTime(29)
        assertFalse(client.shouldOverrideUrlLoading(view, request("${START}#section")))
        advanceTime(1)
        assertEquals(WebViewLoadState.Error(WebViewError.TIMEOUT), session?.state)
    }

    @Test
    fun mapsCurrentMainFrameLoadErrorsAndIgnoresOtherDeliveries() {
        val cases = listOf(
            WebViewClient.ERROR_FAILED_SSL_HANDSHAKE to WebViewError.SECURITY_ERROR,
            WebViewClient.ERROR_TIMEOUT to WebViewError.TIMEOUT,
            WebViewClient.ERROR_CONNECT to WebViewError.LOAD_FAILED,
        )
        for ((code, expected) in cases) {
            val view = open()
            val client = view.webViewClient
            val next = "https://other.test/page"
            client.onPageStarted(view, next, null)
            val error = TestWebResourceError(code)

            client.onReceivedError(view, request(START), error)
            client.onReceivedError(view, request(next, mainFrame = false), error)
            assertEquals(WebViewLoadState.Loading, session?.state)

            client.onReceivedError(view, request(next), error)
            client.onPageFinished(view, next)
            assertEquals(WebViewLoadState.Error(expected), session?.state)
        }
    }

    @Test
    fun mapsCurrentMainFrameHttpErrorAndIgnoresOtherDeliveries() {
        val view = open()
        val client = view.webViewClient
        val next = "https://other.test/page"
        client.onPageStarted(view, next, null)
        val response = WebResourceResponse("text/plain", "UTF-8", 503, "Unavailable", emptyMap(), null)

        client.onReceivedHttpError(view, request(START), response)
        client.onReceivedHttpError(view, request(next, mainFrame = false), response)
        assertEquals(WebViewLoadState.Loading, session?.state)

        client.onReceivedHttpError(view, request(next), response)
        client.onPageFinished(view, next)
        assertEquals(WebViewLoadState.Error(WebViewError.HTTP_ERROR), session?.state)
    }

    @Test
    fun rejectsDeliveredPopup() {
        val view = open()
        view.webViewClient.onPageFinished(view, START)
        advanceTime(31)
        assertEquals(WebViewLoadState.Success, session?.state)

        assertFalse(view.webChromeClient!!.onCreateWindow(view, false, true, Message.obtain()))
        assertEquals(WebViewLoadState.Error(WebViewError.INVALID_URL), session?.state)
        assertEquals(1, container.childCount)
    }

    @Test
    @Suppress("DEPRECATION") // A synthetic certificate is sufficient to exercise the callback.
    fun cancelsSslErrorsAndIgnoresLateCompletionForTheFailedDocument() {
        val view = open()
        val certificate = SslCertificate("example.com", "Example CA", Date(0), Date(0))
        val resourceHandler = ReflectionHelpers.callConstructor(SslErrorHandler::class.java)
        val resourceError = SslError(SslError.SSL_EXPIRED, certificate, "${START}image.png")
        view.webViewClient.onReceivedSslError(view, resourceHandler, resourceError)
        assertTrue(shadowOf(resourceHandler).wasCancelCalled())
        assertEquals(WebViewLoadState.Loading, session?.state)

        val pageHandler = ReflectionHelpers.callConstructor(SslErrorHandler::class.java)
        view.webViewClient.onReceivedSslError(view, pageHandler, SslError(SslError.SSL_EXPIRED, certificate, START))
        view.webViewClient.onPageFinished(view, START)
        assertTrue(shadowOf(pageHandler).wasCancelCalled())
        assertFalse(shadowOf(pageHandler).wasProceedCalled())
        assertEquals(WebViewLoadState.Error(WebViewError.SECURITY_ERROR), session?.state)
    }

    @Test
    fun closeCancelsDeadlineAndRetryUsesFreshViewAndFixedStartUrl() {
        val oldView = open()
        val oldClient = oldView.webViewClient
        val oldSession = checkNotNull(session)
        oldSession.close()
        assertEquals(0, container.childCount)
        assertTrue(shadowOf(oldView).wasDestroyCalled())
        advanceTime(31)
        oldClient.onPageFinished(oldView, START)
        assertEquals(WebViewLoadState.Loading, oldSession.state)

        val newView = open()
        assertNotSame(oldView, newView)
        assertEquals(START, shadowOf(newView).lastLoadedUrl)
        oldClient.onPageFinished(oldView, START)
        assertEquals(WebViewLoadState.Loading, session?.state)
        newView.webViewClient.onPageFinished(newView, START)
        assertEquals(WebViewLoadState.Success, session?.state)
    }

    @Test
    fun blocksHttpAndNonHttpMainFrameNavigation() {
        for ((target, expected) in listOf(
            "http://example.com/" to WebViewError.UNSUPPORTED_HTTP,
            "mailto:example@example.com" to WebViewError.INVALID_URL,
        )) {
            val view = open()
            assertTrue(view.webViewClient.shouldOverrideUrlLoading(view, request(target)))
            assertEquals(WebViewLoadState.Error(expected), session?.state)
            assertEquals(START, shadowOf(view).lastLoadedUrl)
        }
    }

    private fun open(): WebView {
        session?.close()
        session = WebViewSession(START) { true }.also { it.attach(container) }
        return container.getChildAt(0) as WebView
    }

    private fun advanceTime(seconds: Long) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(seconds))
    }

    private fun request(url: String, mainFrame: Boolean = true): WebResourceRequest = object : WebResourceRequest {
        override fun getUrl(): Uri = Uri.parse(url)
        override fun isForMainFrame(): Boolean = mainFrame
        override fun isRedirect(): Boolean = false
        override fun hasGesture(): Boolean = true
        override fun getMethod(): String = "GET"
        override fun getRequestHeaders(): Map<String, String> = emptyMap()
    }

    private companion object {
        const val START = "https://example.com/"
    }
}
