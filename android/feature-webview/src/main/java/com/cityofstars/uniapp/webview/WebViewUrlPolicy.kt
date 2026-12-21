package com.cityofstars.uniapp.webview

import java.net.URI
import java.net.URISyntaxException
import java.util.Locale

internal sealed interface WebViewUrl {
    data class Https(val value: String) : WebViewUrl {
        val documentUrl: String get() = value.substringBefore('#')
    }

    data class Rejected(val error: WebViewError) : WebViewUrl
}

internal fun classifyWebViewUrl(value: String): WebViewUrl {
    val invalid = WebViewUrl.Rejected(WebViewError.INVALID_URL)
    val uri = try {
        URI(value).parseServerAuthority()
    } catch (_: URISyntaxException) {
        return invalid
    }
    val scheme = uri.scheme?.lowercase(Locale.ROOT)
    val host = uri.host?.lowercase(Locale.ROOT) ?: return invalid
    val authority = uri.rawAuthority ?: return invalid
    if (uri.rawUserInfo != null || '%' in authority || authority.endsWith(':') ||
        uri.port != -1 && uri.port !in 1..65535
    ) {
        return invalid
    }

    return when (scheme) {
        "http" -> WebViewUrl.Rejected(WebViewError.UNSUPPORTED_HTTP)
        "https" -> WebViewUrl.Https(buildString {
            append("https://")
            append(host)
            if (uri.port != -1 && uri.port != 443) append(':').append(uri.port)
            append(uri.rawPath.ifEmpty { "/" })
            uri.rawQuery?.let { append('?').append(it) }
            uri.rawFragment?.let { append('#').append(it) }
        })
        else -> invalid
    }
}
