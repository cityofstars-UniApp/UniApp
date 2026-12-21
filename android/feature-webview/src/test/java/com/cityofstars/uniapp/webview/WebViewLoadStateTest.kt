package com.cityofstars.uniapp.webview

import org.junit.Assert.assertEquals
import org.junit.Test

class WebViewLoadStateTest {
    @Test
    fun onlyCurrentDocumentCanFinishAndFragmentDoesNotChangeIdentity() {
        val load = WebViewLoad()
        load.start(WebViewUrl.Https("https://example.com/first"))
        load.start(WebViewUrl.Https("https://other.test/second?q=1"))
        load.finish("https://example.com/first")
        load.finish("https://other.test/second?q=2")
        assertEquals(WebViewLoadState.Loading, load.state)
        load.finish("https://other.test:443/second?q=1#section")
        assertEquals(WebViewLoadState.Success, load.state)
    }

    @Test
    fun errorIsTerminalForItsSession() {
        val load = WebViewLoad()
        val target = WebViewUrl.Https("https://example.com/")
        load.start(target)
        load.fail(WebViewError.HTTP_ERROR)
        load.start(target)
        load.finish(target.value)
        load.fail(WebViewError.TIMEOUT)
        assertEquals(WebViewLoadState.Error(WebViewError.HTTP_ERROR), load.state)
    }
}
