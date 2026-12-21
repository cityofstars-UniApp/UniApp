package com.cityofstars.uniapp

import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.core.view.children
import androidx.test.espresso.Espresso.pressBack
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowNetworkCapabilities
import java.time.Duration

@RunWith(AndroidJUnit4::class)
class SentenceVocabNavigationTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Before
    fun configureInternet() {
        compose.runOnIdle {
            val manager = compose.activity.getSystemService(ConnectivityManager::class.java)
            val network = checkNotNull(manager.activeNetwork)
            val capabilities = ShadowNetworkCapabilities.newInstance()
            shadowOf(capabilities).addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            shadowOf(manager).setNetworkCapabilities(network, capabilities)
        }
    }

    @Test
    fun onlineRouteReleasesWebViewAndDeadlineOnBothBackActions() {
        val buttonView = openOnline()
        compose.onNodeWithText("Back").performClick()
        assertReleasedAfterBack(buttonView)

        val systemView = openOnline()
        assertNotSame(buttonView, systemView)
        pressBack()
        assertReleasedAfterBack(systemView)
    }

    @Test
    @Suppress("DEPRECATION") // The connectivity shadow uses NetworkInfo for the active network.
    fun offlineRetryLoadsFixedUrlAfterConnectivityReturns() {
        val connectivity = shadowOf(compose.activity.getSystemService(ConnectivityManager::class.java))
        val online = compose.runOnIdle {
            val info = checkNotNull(compose.activity.getSystemService(ConnectivityManager::class.java).activeNetworkInfo)
            connectivity.setActiveNetworkInfo(null)
            info
        }
        compose.onNodeWithText("SentenceVocab").performClick()
        compose.onNodeWithText("No network connection.").assertIsDisplayed()
        assertNull(compose.runOnIdle { compose.activity.window.decorView.findWebView() })

        compose.runOnIdle { connectivity.setActiveNetworkInfo(online) }
        compose.onNodeWithText("Retry").performClick()
        compose.onNodeWithText("No network connection.").assertDoesNotExist()
        assertFixedUrlLoaded()
    }

    @Test
    fun retryAfterHttpErrorReplacesTheDestroyedWebView() {
        val failedView = openOnline()
        compose.runOnIdle {
            val request = object : WebResourceRequest {
                override fun getUrl(): Uri = Uri.parse(START_URL)
                override fun isForMainFrame(): Boolean = true
                override fun isRedirect(): Boolean = false
                override fun hasGesture(): Boolean = false
                override fun getMethod(): String = "GET"
                override fun getRequestHeaders(): Map<String, String> = emptyMap()
            }
            val response = WebResourceResponse("text/plain", "UTF-8", 503, "Unavailable", emptyMap(), null)
            failedView.webViewClient.onReceivedHttpError(failedView, request, response)
        }
        compose.onNodeWithText("The website returned an error.").assertIsDisplayed()
        assertReleased(failedView)

        compose.onNodeWithText("Retry").performClick()
        compose.onNodeWithText("The website returned an error.").assertDoesNotExist()
        assertNotSame(failedView, assertFixedUrlLoaded())
    }

    private fun openOnline(): WebView {
        compose.onNodeWithText("SentenceVocab").performClick()
        return assertFixedUrlLoaded()
    }

    private fun assertFixedUrlLoaded(): WebView = compose.runOnIdle {
        val view = checkNotNull(compose.activity.window.decorView.findWebView())
        assertEquals(START_URL, shadowOf(view).lastLoadedUrl)
        view
    }

    private fun assertReleasedAfterBack(view: WebView) {
        compose.onNodeWithText("My apps").assertIsDisplayed()
        assertReleased(view)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(31))
        compose.onNodeWithText("My apps").assertIsDisplayed()
        compose.onNodeWithText("The page took too long to load.").assertDoesNotExist()
    }

    private fun assertReleased(view: WebView) = compose.runOnIdle {
        assertNull(view.parent)
        assertTrue(shadowOf(view).wasDestroyCalled())
        assertNull(compose.activity.window.decorView.findWebView())
    }

    private fun View.findWebView(): WebView? = when (this) {
        is WebView -> this
        is ViewGroup -> children.firstNotNullOfOrNull { it.findWebView() }
        else -> null
    }

    private companion object {
        const val START_URL = "https://cityofstarso-o.github.io/SentenceVocab/"
    }
}
