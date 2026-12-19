package com.cityofstars.uniapp.github

import com.cityofstars.uniapp.credentials.CredentialReader
import com.cityofstars.uniapp.credentials.RestrictedCredentialAccess
import com.cityofstars.uniapp.shared.GistCreateError
import com.cityofstars.uniapp.shared.GistCreateRequest
import com.cityofstars.uniapp.shared.GistCreateResult
import com.cityofstars.uniapp.shared.PatValidationOutcome
import java.net.InetAddress
import java.io.IOException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.Call
import okhttp3.Dns
import okhttp3.EventListener
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.asResponseBody
import okhttp3.ResponseBody.Companion.toResponseBody
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okhttp3.mockwebserver.SocketPolicy
import okio.Buffer
import okio.ForwardingSource
import okio.buffer
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], manifest = Config.NONE)
@OptIn(RestrictedCredentialAccess::class)
class GitHubServicesTest {
    private val server = MockWebServer()
    private val fakePat = "fake-transport-token-for-tests"
    private val payload = GistCreateRequest(
        files = mapOf("sample.json" to "{\"quoted\": \"opaque 文本\"}", "notes.txt" to "one\ntwo"),
        description = "local fixture",
    )

    @Before fun startServer() = server.start(InetAddress.getByName("127.0.0.1"), 0)
    @After fun stopServer() = server.shutdown()

    @Test
    fun validationMapsStatusesAndSendsOnlyTheExpectedGet() = runBlocking {
        val validator = services().patValidator
        for ((status, expected) in mapOf(
            200 to PatValidationOutcome.VALID,
            401 to PatValidationOutcome.INVALID,
            404 to PatValidationOutcome.INVALID,
            204 to PatValidationOutcome.INDETERMINATE,
            403 to PatValidationOutcome.INDETERMINATE,
            500 to PatValidationOutcome.INDETERMINATE,
        )) {
            server.enqueue(MockResponse().setResponseCode(status).setBody(if (status == 204) "" else fakePat))
            val outcome = validator.validateSaved()
            assertEquals(expected, outcome)
            assertFalse(outcome.toString().contains(fakePat))
            assertRequest(recordedRequest(), "GET", "")
        }
        assertEquals(6, server.requestCount)
    }

    @Test
    fun validationDoesNotFollowRedirectsOrRetryServerResponses() = runBlocking {
        val validator = services().patValidator
        for (status in listOf(301, 307, 408, 503)) {
            server.enqueue(singleAttemptResponse(status))
            assertEquals(PatValidationOutcome.INDETERMINATE, validator.validateSaved())
            assertRequest(recordedRequest(), "GET", "")
            assertNull(server.takeRequest(150, TimeUnit.MILLISECONDS))
        }
        assertEquals(4, server.requestCount)
    }

    @Test
    fun creationMapsStatusesAndSendsOnlyOpaqueFiles() = runBlocking {
        val gist = services().gistCreateService
        val expected = mapOf(
            201 to GistCreateResult.Created,
            200 to failed(GistCreateError.UNKNOWN),
            202 to failed(GistCreateError.UNKNOWN),
            204 to failed(GistCreateError.UNKNOWN),
            401 to failed(GistCreateError.AUTH),
            404 to failed(GistCreateError.AUTH),
            403 to failed(GistCreateError.RATE_LIMIT),
            429 to failed(GistCreateError.RATE_LIMIT),
            422 to failed(GistCreateError.UNKNOWN),
            500 to failed(GistCreateError.UNKNOWN),
        )
        for ((status, result) in expected) {
            val public = status == 202
            val responseBody = if (status == 204) "" else "unparseable response: $fakePat"
            server.enqueue(MockResponse().setResponseCode(status).setBody(responseBody))
            val actual = gist.create(payload.copy(public = public))
            assertEquals(result, actual)
            assertFalse(actual.toString().contains(fakePat))
            val request = recordedRequest()
            val body = request.body.readUtf8()
            assertRequest(request, "POST", body)
            assertEquals("application/json", request.getHeader("Content-Type"))
            val json = JSONObject(body)
            assertEquals(setOf("description", "public", "files"), json.keys().asSequence().toSet())
            assertEquals(payload.description, json.getString("description"))
            assertEquals(public, json.getBoolean("public"))
            val files = json.getJSONObject("files")
            assertEquals(payload.files.keys, files.keys().asSequence().toSet())
            payload.files.forEach { (name, value) ->
                assertEquals(value, files.getJSONObject(name).getString("content"))
            }
        }
        assertEquals(expected.size, server.requestCount)
    }

    @Test
    fun creationNeverReplaysItsOneShotBody() = runBlocking {
        assertTrue(GistRequestBody(payload).isOneShot())
        val gist = services().gistCreateService
        for (status in listOf(301, 307, 408, 503)) {
            server.enqueue(singleAttemptResponse(status))
            assertEquals(failed(GistCreateError.UNKNOWN), gist.create(payload))
            assertEquals("POST", recordedRequest().method)
            assertNull(server.takeRequest(150, TimeUnit.MILLISECONDS))
        }
        assertEquals(4, server.requestCount)
    }

    @Test
    fun localGuardsSendNoRequestsAndNeverExposeInvalidHeaderValues() = runBlocking {
        val noCredentials = services(pat = null)
        assertEquals(PatValidationOutcome.INDETERMINATE, noCredentials.patValidator.validateSaved())
        assertEquals(failed(GistCreateError.NO_CREDENTIALS), noCredentials.gistCreateService.create(payload))

        val gist = services().gistCreateService
        assertEquals(failed(GistCreateError.UNKNOWN), gist.create(payload.copy(files = emptyMap())))
        assertEquals(failed(GistCreateError.UNKNOWN), gist.create(payload.copy(files = mapOf(" " to "ignored"))))

        val unsafe = services(pat = "$fakePat\ninvalid-header")
        assertEquals(PatValidationOutcome.INDETERMINATE, unsafe.patValidator.validateSaved())
        assertEquals(failed(GistCreateError.UNKNOWN), unsafe.gistCreateService.create(payload))
        assertEquals(0, server.requestCount)
    }

    @Test
    fun credentialReadFailureReturnsLocalFailureWithoutSendingRequests() = runBlocking {
        val github = GitHubServices(
            CredentialReader { throw IOException("fixture storage failure") },
            OkHttpClient(), server.url("/gists"), 1_000, 1_000, 1_000,
        )

        assertEquals(failed(GistCreateError.UNKNOWN), github.gistCreateService.create(payload))
        assertEquals(PatValidationOutcome.INDETERMINATE, github.patValidator.validateSaved())
        assertEquals(0, server.requestCount)
    }

    @Test
    fun productionFactoryUsesTheFixedHttpsGistsEndpointForBothOperations() = runBlocking {
        val intercepted = mutableListOf<Pair<String, String>>()
        val client = OkHttpClient.Builder()
            .dns(object : Dns {
                override fun lookup(hostname: String): List<InetAddress> =
                    throw UnknownHostException("Outbound DNS is disabled in this test")
            })
            .addInterceptor { chain ->
                val request = chain.request()
                intercepted.add(request.method to request.url.toString())
                Response.Builder()
                    .request(request)
                    .protocol(Protocol.HTTP_1_1)
                    .code(if (request.method == "GET") 200 else 201)
                    .message("Offline stub")
                    .body("".toResponseBody())
                    .build()
            }
            .build()
        val github = GitHubServices.create(CredentialReader { fakePat }, client)

        assertEquals(PatValidationOutcome.VALID, github.patValidator.validateSaved())
        assertEquals(GistCreateResult.Created, github.gistCreateService.create(payload))
        assertEquals(
            listOf("GET" to "https://api.github.com/gists", "POST" to "https://api.github.com/gists"),
            intercepted,
        )
    }

    @Test
    fun disconnectAndTimeoutMapWithoutRetrying() = runBlocking {
        val github = services(readTimeoutMillis = 200)
        for (policy in listOf(SocketPolicy.DISCONNECT_AFTER_REQUEST, SocketPolicy.NO_RESPONSE)) {
            server.enqueue(MockResponse().setSocketPolicy(policy))
            assertEquals(PatValidationOutcome.INDETERMINATE, github.patValidator.validateSaved())
            assertEquals("GET", recordedRequest().method)
            server.enqueue(MockResponse().setSocketPolicy(policy))
            assertEquals(failed(GistCreateError.NETWORK), github.gistCreateService.create(payload))
            assertEquals("POST", recordedRequest().method)
        }
        assertEquals(4, server.requestCount)
    }

    @Test
    fun creationBodyTimeoutAfterHeadersMapsToNetwork() = runBlocking {
        val gist = services(readTimeoutMillis = 200).gistCreateService
        server.enqueue(
            MockResponse().setResponseCode(201).setBody("unread response")
                .setBodyDelay(1, TimeUnit.SECONDS),
        )
        assertEquals(failed(GistCreateError.NETWORK), gist.create(payload))
        assertEquals("POST", recordedRequest().method)
        assertEquals(1, server.requestCount)
    }

    @Test
    fun cancellationInterruptsValidationWhileAwaitingHeaders() = runBlocking {
        val cancelled = CompletableDeferred<Unit>()
        val github = services(listener = listener(cancelled))
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))
        withTimeout(5_000) {
            val validation = async { github.patValidator.validateSaved() }
            assertEquals("GET", requestWithoutBlockingCaller().method)
            validation.cancel()
            assertTrue(runCatching { validation.await() }.exceptionOrNull() is CancellationException)
            cancelled.await()
        }
        assertEquals(1, server.requestCount)
    }

    @Test
    fun cancellationInterruptsCreationDuringResponseBodyRead() = runBlocking {
        val cancelled = CompletableDeferred<Unit>()
        val reading = CompletableDeferred<Unit>()
        val readInterrupted = CompletableDeferred<Unit>()
        val github = services(readTimeoutMillis = 30_000, listener = listener(cancelled)) {
            addNetworkInterceptor { chain ->
                val response = chain.proceed(chain.request())
                val body = checkNotNull(response.body)
                val source = object : ForwardingSource(body.source()) {
                    override fun read(sink: Buffer, byteCount: Long): Long {
                        reading.complete(Unit)
                        try {
                            return super.read(sink, byteCount)
                        } catch (failure: IOException) {
                            readInterrupted.complete(Unit)
                            throw failure
                        }
                    }
                }
                response.newBuilder().body(source.buffer().asResponseBody(body.contentType(), body.contentLength()))
                    .build()
            }
        }
        server.enqueue(
            MockResponse().setResponseCode(201).setBody("a".repeat(8_192))
                .throttleBody(1_024, 1, TimeUnit.SECONDS),
        )
        withTimeout(5_000) {
            val creation = async { github.gistCreateService.create(payload) }
            reading.await()
            assertFalse(creation.isCompleted)
            creation.cancel()
            assertTrue(runCatching { creation.await() }.exceptionOrNull() is CancellationException)
            cancelled.await()
            readInterrupted.await()
        }
        assertEquals(1, server.requestCount)
    }

    @Test
    fun cancellationWinsOverLocalEarlyReturns() = runBlocking {
        val configured = services()
        val unconfigured = services(pat = null)
        launch(start = CoroutineStart.UNDISPATCHED) {
            currentCoroutineContext().cancel()
            for (operation in listOf<suspend () -> Any>(
                { unconfigured.patValidator.validateSaved() },
                { unconfigured.gistCreateService.create(payload) },
                { configured.gistCreateService.create(payload.copy(files = emptyMap())) },
            )) {
                assertTrue(runCatching { operation() }.exceptionOrNull() is CancellationException)
            }
        }.join()
        assertEquals(0, server.requestCount)
    }

    private fun services(
        pat: String? = fakePat,
        readTimeoutMillis: Long = 800,
        listener: EventListener = EventListener.NONE,
        configure: OkHttpClient.Builder.() -> Unit = {},
    ): GitHubServices = GitHubServices(
        CredentialReader { pat },
        // Deliberately leave OkHttp's retry/redirect defaults enabled on the supplied client.
        OkHttpClient.Builder().eventListener(listener).apply(configure).build(),
        server.url("/gists"),
        1_000, readTimeoutMillis, readTimeoutMillis,
    )

    private fun listener(cancelled: CompletableDeferred<Unit>) =
        object : EventListener() {
            override fun canceled(call: Call) {
                cancelled.complete(Unit)
            }
        }

    private fun singleAttemptResponse(status: Int) = MockResponse()
        .setResponseCode(status)
        .addHeader("Location", server.url("/never-follow"))
        .addHeader("Retry-After", "0")

    private fun assertRequest(request: RecordedRequest, method: String, body: String) {
        assertEquals(method, request.method)
        assertEquals("/gists", request.path)
        assertEquals(server.url("/gists"), request.requestUrl)
        assertEquals("application/vnd.github+json", request.getHeader("Accept"))
        assertTrue(request.getHeader("Authorization") == "Bearer $fakePat")
        assertFalse(body.contains(fakePat))
    }

    private fun recordedRequest(): RecordedRequest =
        checkNotNull(server.takeRequest(2, TimeUnit.SECONDS))

    private suspend fun requestWithoutBlockingCaller(): RecordedRequest =
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { recordedRequest() }

    private fun failed(error: GistCreateError) = GistCreateResult.Failed(error)
}
