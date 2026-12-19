package com.cityofstars.uniapp.github

import com.cityofstars.uniapp.credentials.CredentialReader
import com.cityofstars.uniapp.credentials.RestrictedCredentialAccess
import com.cityofstars.uniapp.shared.GistCreateError
import com.cityofstars.uniapp.shared.GistCreateRequest
import com.cityofstars.uniapp.shared.GistCreateResult
import com.cityofstars.uniapp.shared.GistCreateService
import com.cityofstars.uniapp.shared.PatValidationOutcome
import com.cityofstars.uniapp.shared.PatValidator
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Authenticator
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.Response
import okio.BufferedSink
import okio.blackholeSink
import org.json.JSONObject

class GitHubServices @RestrictedCredentialAccess internal constructor(
    reader: CredentialReader,
    client: OkHttpClient,
    endpoint: HttpUrl,
    connectTimeoutMillis: Long,
    validationReadTimeoutMillis: Long,
    creationReadTimeoutMillis: Long,
) {
    @OptIn(RestrictedCredentialAccess::class)
    private val adapter = GitHubAdapter(
        reader, client, endpoint, connectTimeoutMillis, validationReadTimeoutMillis, creationReadTimeoutMillis,
    )

    val patValidator: PatValidator = adapter
    val gistCreateService: GistCreateService = adapter

    companion object {
        @RestrictedCredentialAccess
        fun create(reader: CredentialReader, client: OkHttpClient): GitHubServices =
            GitHubServices(reader, client, "https://api.github.com/gists".toHttpUrl(), 10_000, 10_000, 30_000)
    }
}

@OptIn(RestrictedCredentialAccess::class)
private class GitHubAdapter(
    private val reader: CredentialReader,
    client: OkHttpClient,
    private val endpoint: HttpUrl,
    connectTimeoutMillis: Long,
    validationReadTimeoutMillis: Long,
    creationReadTimeoutMillis: Long,
) : PatValidator, GistCreateService {
    private val createClient = client.newBuilder()
        .authenticator(Authenticator.NONE)
        .proxyAuthenticator(Authenticator.NONE)
        .retryOnConnectionFailure(false)
        .followRedirects(false)
        .followSslRedirects(false)
        .connectTimeout(connectTimeoutMillis, TimeUnit.MILLISECONDS)
        .readTimeout(creationReadTimeoutMillis, TimeUnit.MILLISECONDS)
        .build()

    private val validateClient = createClient.newBuilder()
        .readTimeout(validationReadTimeoutMillis, TimeUnit.MILLISECONDS)
        .addNetworkInterceptor { chain ->
            // OkHttp can follow a 503 Retry-After response even with recovery disabled.
            val request = chain.request()
            val sent = checkNotNull(request.tag(AtomicBoolean::class.java))
            if (!sent.compareAndSet(false, true)) throw IOException("Repeated GitHub request")
            chain.proceed(request)
        }
        .build()

    override suspend fun validateSaved(): PatValidationOutcome {
        currentCoroutineContext().ensureActive()
        val code = try {
            val pat = savedPat()
            if (pat == null || !pat.isHeaderSafe()) return PatValidationOutcome.INDETERMINATE
            val request = githubRequest(pat)
                .tag(AtomicBoolean::class.java, AtomicBoolean())
                .get()
                .build()
            validateClient.newCall(request).awaitStatus()
        } catch (_: IOException) {
            currentCoroutineContext().ensureActive()
            null
        }
        return when (code) {
            200 -> PatValidationOutcome.VALID
            401, 404 -> PatValidationOutcome.INVALID
            else -> PatValidationOutcome.INDETERMINATE
        }
    }

    override suspend fun create(request: GistCreateRequest): GistCreateResult {
        currentCoroutineContext().ensureActive()
        val pat = try {
            savedPat()
        } catch (_: IOException) {
            currentCoroutineContext().ensureActive()
            return GistCreateResult.Failed(GistCreateError.UNKNOWN)
        }
        if (pat == null) return GistCreateResult.Failed(GistCreateError.NO_CREDENTIALS)
        if (!pat.isHeaderSafe() || request.files.isEmpty() || request.files.keys.any(String::isBlank)) {
            currentCoroutineContext().ensureActive()
            return GistCreateResult.Failed(GistCreateError.UNKNOWN)
        }
        val code = try {
            val httpRequest = githubRequest(pat).post(GistRequestBody(request)).build()
            createClient.newCall(httpRequest).awaitStatus(drainBody = true)
        } catch (_: IOException) {
            currentCoroutineContext().ensureActive()
            return GistCreateResult.Failed(GistCreateError.NETWORK)
        }
        return when (code) {
            201 -> GistCreateResult.Created
            401, 404 -> GistCreateResult.Failed(GistCreateError.AUTH)
            403, 429 -> GistCreateResult.Failed(GistCreateError.RATE_LIMIT)
            else -> GistCreateResult.Failed(GistCreateError.UNKNOWN)
        }
    }

    private suspend fun savedPat(): String? = withContext(Dispatchers.IO) {
        reader.readPat()?.takeUnless(String::isBlank).also { currentCoroutineContext().ensureActive() }
    }

    private fun githubRequest(pat: String): Request.Builder = Request.Builder()
        .url(endpoint)
        .header("Authorization", "Bearer $pat")
        .header("Accept", "application/vnd.github+json")

    // Reject values that would make HTTP header construction throw with the raw value attached.
    private fun String.isHeaderSafe(): Boolean = all { it in '!'..'~' }
}

internal class GistRequestBody(request: GistCreateRequest) : RequestBody() {
    private val bytes = JSONObject()
        .put("description", request.description)
        .put("public", request.public)
        .put("files", JSONObject().apply {
            request.files.forEach { (name, content) -> put(name, JSONObject().put("content", content)) }
        })
        .toString()
        .toByteArray(Charsets.UTF_8)

    override fun contentType() = "application/json".toMediaType()
    override fun contentLength() = bytes.size.toLong()
    override fun isOneShot() = true

    override fun writeTo(sink: BufferedSink) {
        sink.write(bytes)
    }
}

private suspend fun Call.awaitStatus(drainBody: Boolean = false): Int {
    currentCoroutineContext().ensureActive()
    return suspendCancellableCoroutine { continuation ->
        continuation.invokeOnCancellation { cancel() }
        if (!continuation.isActive) return@suspendCancellableCoroutine
        enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (continuation.isActive) continuation.resumeWithException(IOException("GitHub request failed"))
            }

            override fun onResponse(call: Call, response: Response) {
                val code = try {
                    response.use {
                        if (drainBody && continuation.isActive) {
                            it.body?.source()?.readAll(blackholeSink())
                        }
                        it.code
                    }
                } catch (_: IOException) {
                    if (continuation.isActive) continuation.resumeWithException(IOException("GitHub response failed"))
                    return
                }
                if (continuation.isActive) continuation.resume(code)
            }
        })
    }
}
