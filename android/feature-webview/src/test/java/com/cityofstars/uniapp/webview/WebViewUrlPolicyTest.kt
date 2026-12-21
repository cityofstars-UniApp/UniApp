package com.cityofstars.uniapp.webview

import org.junit.Assert.assertEquals
import org.junit.Test

class WebViewUrlPolicyTest {
    @Test
    fun rejectsUnsupportedOrAmbiguousAddresses() {
        val invalid = listOf(
            "", " ", "https://", "https:///path", "//example.com", "https:example.com",
            "ftp://example.com", "mailto:user@example.com", "file:///etc/test",
            "https://user@example.com/", "https://user:password@example.com/",
            "https://example.com:/", "https://example.com:0", "https://example.com:65536",
            "https://example.com:-1", "http://example.com:abc",
            "https://ex%61mple.com", "https://example.com%2F.other.test",
            "https://exam ple.com", "https://exam\nple.com", "https://exam\u0000ple.com",
            "https://[fe80::1%25eth0]/", "https://example.com\\other.test",
        )
        for (address in invalid) {
            assertEquals(address, WebViewUrl.Rejected(WebViewError.INVALID_URL), classifyWebViewUrl(address))
        }
    }

    @Test
    fun identifiesValidHttpButOnlyProducesLoadableHttpsAddresses() {
        assertEquals(WebViewUrl.Rejected(WebViewError.UNSUPPORTED_HTTP), classifyWebViewUrl("HTTP://Example.com:80/"))
        assertEquals(
            WebViewUrl.Https("https://example.com/a%2Fb?q=a%2Bb&x=#bookmark"),
            classifyWebViewUrl("HTTPS://Example.COM:443/a%2Fb?q=a%2Bb&x=#bookmark"),
        )
        assertEquals(WebViewUrl.Https("https://[::1]:8443/"), classifyWebViewUrl("https://[::1]:8443"))
        assertEquals(WebViewUrl.Https("https://example.com/?#"), classifyWebViewUrl("https://example.com?#"))
    }
}
