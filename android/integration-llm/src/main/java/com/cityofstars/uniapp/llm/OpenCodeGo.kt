package com.cityofstars.uniapp.llm

import com.cityofstars.uniapp.credentials.CredentialReader
import com.cityofstars.uniapp.credentials.RestrictedCredentialAccess
import java.io.IOException
import java.io.InterruptedIOException
import java.net.Inet4Address
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Authenticator
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Dns
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okio.BufferedSink
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

@OptIn(RestrictedCredentialAccess::class)
class OpenCodeGo @RestrictedCredentialAccess internal constructor(
    private val keyReader: CredentialReader,
    private val model: suspend () -> String,
    private val systemPrompt: suspend () -> String,
    http: OkHttpClient,
    private val baseUrl: HttpUrl,
    callTimeoutMillis: Long = 60_000,
) : LlmService, LlmCatalog, LlmKeyValidator {
    internal val client = http.newBuilder()
        .dns(Ipv4FirstDns(http.dns))
        .authenticator(Authenticator.NONE)
        .proxyAuthenticator(Authenticator.NONE)
        .retryOnConnectionFailure(false)
        .followRedirects(false)
        .followSslRedirects(false)
        .connectTimeout(10, TimeUnit.SECONDS)
        .callTimeout(callTimeoutMillis, TimeUnit.MILLISECONDS)
        .readTimeout(callTimeoutMillis, TimeUnit.MILLISECONDS)
        .writeTimeout(callTimeoutMillis, TimeUnit.MILLISECONDS)
        .cache(null)
        .apply {
            interceptors().clear()
            networkInterceptors().clear()
        }
        .addNetworkInterceptor { chain ->
            val request = chain.request()
            val sent = checkNotNull(request.tag(AtomicBoolean::class.java))
            if (!sent.compareAndSet(false, true)) throw IOException("Repeated OpenCode Go request")
            val response = chain.proceed(request)
            // OkHttp can follow a 503 Retry-After even with recovery disabled.
            if (response.code == 503) response.newBuilder().removeHeader("Retry-After").build()
            else response
        }
        .build()

    override fun openSession(): LlmSession {
        val id = UUID.randomUUID().toString()
        return LlmSession { message -> ask(id, message) }
    }

    override suspend fun validateSaved(): LlmKeyStatus {
        val key = try {
            readKey()
        } catch (_: IOException) {
            return LlmKeyStatus.INDETERMINATE
        }
        if (key == null || !key.isHeaderSafe()) return LlmKeyStatus.INDETERMINATE
        return call(request("v1/usage", key).get().build(), { LlmKeyStatus.INDETERMINATE }) { response ->
            when (response.code) {
                200 -> LlmKeyStatus.VALID
                401 -> LlmKeyStatus.INVALID
                403 -> LlmKeyStatus.NOT_ENTITLED
                else -> LlmKeyStatus.INDETERMINATE
            }
        }
    }

    override suspend fun load(): LlmCatalogResult =
        call<LlmCatalogResult>(request("v1/models").get().build(), LlmCatalogResult::Failed) { response ->
            if (!response.isSuccessful) LlmCatalogResult.Failed(httpError(response.code))
            else {
                val models = JSONObject(response.body?.string().orEmpty()).getJSONArray("data")
                val usable = (0 until models.length()).mapNotNull { index ->
                    val entry = models.optJSONObject(index) ?: return@mapNotNull null
                    val id = (entry.opt("id") as? String)?.takeIf(String::isNotBlank) ?: return@mapNotNull null
                    val modalities = entry.optJSONObject("modalities")
                    if (entry.optJSONObject("api")?.optJSONObject("chat-completions") == null ||
                        !modalities?.optJSONArray("input").includesText() ||
                        !modalities?.optJSONArray("output").includesText()
                    ) return@mapNotNull null
                    LlmModel(id, (entry.opt("name") as? String)?.takeIf(String::isNotBlank) ?: id)
                }.distinctBy(LlmModel::id)
                LlmCatalogResult.Models(usable)
            }
        }

    private suspend fun ask(id: String, message: String): LlmResult {
        if (message.isBlank()) return LlmResult.Failed(LlmError.INVALID_INPUT)
        val key = try {
            readKey()
        } catch (_: IOException) {
            return LlmResult.Failed(LlmError.NOT_CONFIGURED)
        } ?: return LlmResult.Failed(LlmError.NOT_CONFIGURED)
        if (!key.isHeaderSafe()) return LlmResult.Failed(LlmError.AUTHENTICATION)
        val selectedModel = model()
        val prompt = systemPrompt()
        val messages = JSONArray().apply {
            if (prompt.isNotBlank()) put(message("system", prompt))
            put(message("user", message))
        }
        val body = JSONObject().put("model", selectedModel).put("stream", false).put("messages", messages)
            .toString().toRequestBody("application/json".toMediaType())
        val request = request("openai/v1/chat/completions", key)
            .header("x-opencode-session", id)
            .post(object : RequestBody() {
                override fun contentType() = body.contentType()
                override fun contentLength() = body.contentLength()
                override fun isOneShot() = true
                override fun writeTo(sink: BufferedSink) = body.writeTo(sink)
            })
            .build()
        return call<LlmResult>(request, LlmResult::Failed) { response ->
            if (!response.isSuccessful) LlmResult.Failed(httpError(response.code))
            else {
                val json = JSONObject(response.body?.string().orEmpty())
                val content = json.getJSONArray("choices").getJSONObject(0)
                    .getJSONObject("message").opt("content") as? String
                if (content.isNullOrBlank()) LlmResult.Failed(LlmError.INVALID_RESPONSE)
                else {
                    val actualModel = (json.opt("model") as? String)?.takeIf(String::isNotBlank) ?: selectedModel
                    LlmResult.Answer(content, actualModel)
                }
            }
        }
    }

    private suspend fun readKey(): String? = withContext(Dispatchers.IO) {
        keyReader.read()?.takeUnless(String::isBlank)
    }

    private fun request(path: String, key: String? = null) = Request.Builder()
        .url(baseUrl.newBuilder().addPathSegments(path).build())
        .header("Accept", "application/json")
        .apply { if (key != null) header("Authorization", "Bearer $key") }
        .tag(AtomicBoolean::class.java, AtomicBoolean())

    private suspend fun <T> call(
        request: Request,
        failure: (LlmError) -> T,
        parse: (Response) -> T,
    ): T {
        currentCoroutineContext().ensureActive()
        return suspendCancellableCoroutine { continuation ->
            val call = client.newCall(request)
            continuation.invokeOnCancellation { call.cancel() }
            if (!continuation.isActive) return@suspendCancellableCoroutine
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (continuation.isActive) continuation.resume(failure(e.error()))
                }

                override fun onResponse(call: Call, response: Response) {
                    val result = try {
                        response.use {
                            if (!continuation.isActive) return
                            parse(it)
                        }
                    } catch (error: IOException) {
                        failure(error.error())
                    } catch (_: JSONException) {
                        failure(LlmError.INVALID_RESPONSE)
                    }
                    if (continuation.isActive) continuation.resume(result)
                }
            })
        }
    }

    companion object {
        @RestrictedCredentialAccess
        fun create(
            keyReader: CredentialReader,
            model: suspend () -> String,
            systemPrompt: suspend () -> String,
            http: OkHttpClient,
        ): OpenCodeGo = OpenCodeGo(keyReader, model, systemPrompt, http, "https://opencode.ai/inference/go".toHttpUrl())
    }
}

private class Ipv4FirstDns(private val delegate: Dns) : Dns {
    override fun lookup(hostname: String) = delegate.lookup(hostname)
        .partition { it is Inet4Address }
        .let { (ipv4, remaining) -> ipv4 + remaining }
}

private fun message(role: String, content: String) = JSONObject().put("role", role).put("content", content)

private fun String.isHeaderSafe() = all { it in '!'..'~' }

private fun JSONArray?.includesText() = this != null && (0 until length()).any { opt(it) == "text" }

private fun IOException.error() = if (this is InterruptedIOException) LlmError.TIMEOUT else LlmError.NETWORK

private fun httpError(code: Int) = when (code) {
    401 -> LlmError.AUTHENTICATION
    403 -> LlmError.ACCESS_DENIED
    429 -> LlmError.RATE_LIMIT
    else -> LlmError.HTTP
}
