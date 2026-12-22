package com.cityofstars.uniapp.llm

import com.cityofstars.uniapp.credentials.CredentialReader
import com.cityofstars.uniapp.credentials.RestrictedCredentialAccess
import java.io.IOException
import java.net.InetAddress
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Dns
import okhttp3.EventListener
import okhttp3.OkHttpClient
import okhttp3.HttpUrl
import java.util.concurrent.ConcurrentLinkedQueue
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@OptIn(RestrictedCredentialAccess::class)
class OpenCodeGoTest {
    @get:Rule val server = MockWebServer()
    private var key: String? = "fake-loopback-key"
    private var model = "test-model"
    private var prompt = "test system instruction"

    private fun provider(client: OkHttpClient = OkHttpClient(), timeout: Long = 5_000) =
        OpenCodeGo(CredentialReader { key }, { model }, { prompt }, client, server.url("/inference/go"), timeout)

    @Test fun chatUsesExactPayloadAndKeepsSessionIdAcrossAsks() = runBlocking {
        val adapter = provider()
        val session = adapter.openSession()
        server.enqueue(answer())
        assertEquals(LlmResult.Answer("answer", "test-model"), session.ask("first question"))
        val first = server.takeRequest(5, TimeUnit.SECONDS)!!
        val id = first.getHeader("x-opencode-session")
        assertFalse(id.isNullOrBlank())
        assertEquals("POST", first.method)
        assertEquals("/inference/go/openai/v1/chat/completions", first.path)
        assertEquals("Bearer $key", first.getHeader("Authorization"))
        assertEquals("application/json", first.getHeader("Accept"))
        assertTrue(first.getHeader("Content-Type")!!.startsWith("application/json"))
        val body = JSONObject(first.body.readUtf8())
        assertEquals(setOf("model", "stream", "messages"), body.keys().asSequence().toSet())
        assertEquals(model, body.getString("model"))
        assertFalse(body.getBoolean("stream"))
        val messages = body.getJSONArray("messages")
        assertEquals(2, messages.length())
        assertEquals("system", messages.getJSONObject(0).getString("role"))
        assertEquals(prompt, messages.getJSONObject(0).getString("content"))
        assertEquals("user", messages.getJSONObject(1).getString("role"))
        assertEquals("first question", messages.getJSONObject(1).getString("content"))

        key = "updated-fake-key"
        model = "updated-model"
        prompt = " "
        server.enqueue(MockResponse().setBody(
            """{"model":"reported-model","choices":[{"message":{"content":"answer"}}]}""",
        ))
        assertEquals(LlmResult.Answer("answer", "reported-model"), session.ask("next question"))
        val second = server.takeRequest(5, TimeUnit.SECONDS)!!
        assertEquals(id, second.getHeader("x-opencode-session"))
        assertEquals("Bearer $key", second.getHeader("Authorization"))
        val updated = JSONObject(second.body.readUtf8())
        assertEquals(model, updated.getString("model"))
        assertEquals(1, updated.getJSONArray("messages").length())
        assertEquals("next question", updated.getJSONArray("messages").getJSONObject(0).getString("content"))

        server.enqueue(answer())
        adapter.openSession().ask("fresh session")
        assertNotEquals(id, server.takeRequest(5, TimeUnit.SECONDS)!!.getHeader("x-opencode-session"))
    }

    @Test fun validatesSavedKeyWithOnlyUsageRequest() = runBlocking {
        val adapter = provider()
        val codes = mapOf(200 to LlmKeyStatus.VALID, 401 to LlmKeyStatus.INVALID,
            403 to LlmKeyStatus.NOT_ENTITLED, 429 to LlmKeyStatus.INDETERMINATE, 503 to LlmKeyStatus.INDETERMINATE)
        for ((code, result) in codes) {
            server.enqueue(MockResponse().setResponseCode(code).addHeader("Retry-After", "0"))
            assertEquals(result, adapter.validateSaved())
            val request = server.takeRequest(5, TimeUnit.SECONDS)!!
            assertEquals("GET", request.method)
            assertEquals("/inference/go/v1/usage", request.path)
            assertEquals("Bearer $key", request.getHeader("Authorization"))
            assertEquals(0L, request.bodySize)
        }
        assertEquals(codes.size, server.requestCount)
    }

    @Test fun publicCatalogRequiresTextChatCompletions() = runBlocking {
        val usable = """{"id":"chat","name":"Chat","api":{"chat-completions":{}},"modalities":{"input":["text"],"output":["text"]}}"""
        val responses = """{"id":"responses","api":{"responses":{}},"modalities":{"input":["text"],"output":["text"]}}"""
        val image = """{"id":"image","api":{"chat-completions":{}},"modalities":{"input":["text"],"output":["image/png"]}}"""
        server.enqueue(MockResponse().setBody("""{"data":[$usable,$responses,$image,$usable,{}]}"""))
        val adapter = provider()
        assertEquals(LlmCatalogResult.Models(listOf(LlmModel("chat", "Chat"))), adapter.load())
        val request = server.takeRequest(5, TimeUnit.SECONDS)!!
        assertEquals("/inference/go/v1/models", request.path)
        assertEquals(null, request.getHeader("Authorization"))
        server.enqueue(MockResponse().setResponseCode(429))
        assertEquals(LlmCatalogResult.Failed(LlmError.RATE_LIMIT), adapter.load())
        server.enqueue(MockResponse().setBody("invalid"))
        assertEquals(LlmCatalogResult.Failed(LlmError.INVALID_RESPONSE), adapter.load())
    }

    @Test fun mapsErrorsWithoutReplayingRequestsOrExposingResponseDetails() = runBlocking {
        val adapter = provider()
        val session = adapter.openSession()
        val cases = mapOf(401 to LlmError.AUTHENTICATION, 403 to LlmError.ACCESS_DENIED,
            429 to LlmError.RATE_LIMIT, 302 to LlmError.HTTP, 408 to LlmError.HTTP, 503 to LlmError.HTTP)
        for ((status, error) in cases) {
            server.enqueue(MockResponse().setResponseCode(status).addHeader("Location", server.url("/redirect"))
                .addHeader("Retry-After", "0").setBody("private error detail $key $prompt"))
            assertEquals(LlmResult.Failed(error), session.ask("private question"))
        }
        for (body in listOf("invalid", """{"choices":[]}""", """{"choices":[{"message":{"content":" ","reasoning_content":"hidden"}}]}""",
            """{"choices":[{"message":{"content":42}}]}""")) {
            server.enqueue(MockResponse().setBody(body))
            assertEquals(LlmResult.Failed(LlmError.INVALID_RESPONSE), session.ask("private question"))
        }
        assertEquals(cases.size + 4, server.requestCount)
        assertEquals(LlmResult.Failed(LlmError.INVALID_INPUT), session.ask("  "))
        key = null
        assertEquals(LlmResult.Failed(LlmError.NOT_CONFIGURED), session.ask("test"))
        key = "invalid\nheader"
        assertEquals(LlmResult.Failed(LlmError.AUTHENTICATION), session.ask("test"))
        assertEquals(cases.size + 4, server.requestCount)
    }

    @Test fun dnsPrefersIpv4AndPreservesOrderWithinEachAddressFamily() {
        val firstIpv6 = InetAddress.getByName("2001:db8::2")
        val secondIpv6 = InetAddress.getByName("2001:db8::1")
        val firstIpv4 = InetAddress.getByName("192.0.2.2")
        val secondIpv4 = InetAddress.getByName("192.0.2.1")
        val inheritedDns = object : Dns {
            override fun lookup(hostname: String): List<InetAddress> {
                assertEquals("opencode.ai", hostname)
                return listOf(firstIpv6, firstIpv4, secondIpv6, secondIpv4)
            }
        }
        val client = provider(OkHttpClient.Builder().dns(inheritedDns).build()).client

        assertEquals(listOf(firstIpv4, secondIpv4, firstIpv6, secondIpv6), client.dns.lookup("opencode.ai"))
    }

    @Test fun dnsKeepsIpv6OnlyResultsInResolverOrder() {
        val addresses = listOf(InetAddress.getByName("2001:db8::2"), InetAddress.getByName("2001:db8::1"))
        val inheritedDns = object : Dns {
            override fun lookup(hostname: String) = addresses
        }
        val client = provider(OkHttpClient.Builder().dns(inheritedDns).build()).client

        assertEquals(addresses, client.dns.lookup("opencode.ai"))
    }

    @Test fun derivedClientUsesTheCallBudgetForReadsAndWrites() {
        val client = provider(timeout = 42_000).client
        assertEquals(42_000, client.callTimeoutMillis)
        assertEquals(42_000, client.readTimeoutMillis)
        assertEquals(42_000, client.writeTimeoutMillis)
    }

    @Test fun callTimeoutAndIoFailureAreDistinct() = runBlocking {
        val adapter = provider(timeout = 1_000)
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))
        assertEquals(LlmResult.Failed(LlmError.TIMEOUT), adapter.openSession().ask("test"))
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST))
        assertEquals(LlmResult.Failed(LlmError.NETWORK), provider().openSession().ask("test"))
    }

    @Test fun productionFactoryUsesOnlyTheFixedHttpsRoutes() = runBlocking {
        val urls = ConcurrentLinkedQueue<HttpUrl>()
        val client = OkHttpClient.Builder().eventListener(object : EventListener() {
            override fun callStart(call: Call) {
                urls.add(call.request().url)
                call.cancel()
            }
        }).build()
        val adapter = OpenCodeGo.create(CredentialReader { key }, { model }, { prompt }, client)
        adapter.load()
        adapter.validateSaved()
        adapter.openSession().ask("test")
        assertEquals(listOf(
            "https://opencode.ai/inference/go/v1/models",
            "https://opencode.ai/inference/go/v1/usage",
            "https://opencode.ai/inference/go/openai/v1/chat/completions",
        ), urls.map(HttpUrl::toString))
    }

    @Test fun cancellationCancelsTheActiveCall() = runBlocking {
        val canceled = CountDownLatch(1)
        val client = OkHttpClient.Builder().eventListener(object : EventListener() {
            override fun callFailed(call: Call, ioe: IOException) {
                if (call.isCanceled()) canceled.countDown()
            }
        }).build()
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))
        val request = async { provider(client).openSession().ask("test") }
        try {
            assertNotNull(withContext(Dispatchers.IO) { server.takeRequest(5, TimeUnit.SECONDS) })
        } finally {
            request.cancelAndJoin()
        }
        assertTrue(canceled.await(5, TimeUnit.SECONDS))
        assertEquals(1, server.requestCount)
    }

    private fun answer() = MockResponse().setBody(
        """{"choices":[{"message":{"content":"answer","reasoning_content":"hidden"}}]}""",
    )
}
