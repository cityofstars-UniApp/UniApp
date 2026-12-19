package com.cityofstars.uniapp.capture.push

import com.cityofstars.uniapp.credentials.CredentialReader
import com.cityofstars.uniapp.credentials.RestrictedCredentialAccess
import com.cityofstars.uniapp.github.GitHubServices
import java.net.InetAddress
import java.net.Proxy
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(RestrictedCredentialAccess::class)
class PushGitHubIntegrationTest {
    @Test
    fun fixedEndpointAdapterCreatesOneSecretGistAndDeletesOnlyAfter201() = runBlocking {
        MockWebServer().use { server ->
            server.start(InetAddress.getByName("127.0.0.1"), 0)
            val client = OkHttpClient.Builder()
                .proxy(Proxy.NO_PROXY)
                .addInterceptor { chain ->
                    val request = chain.request()
                    check(request.url.toString() == "https://api.github.com/gists")
                    chain.proceed(request.newBuilder().url(server.url("/gists")).build())
                }
                .build()
            val gist = GitHubServices.create(CredentialReader { "fake-local-test-token" }, client).gistCreateService
            val rows = listOf(row("b", 2), row("a", 1, label = "  "))
            val store = PushTestStore(rows.toMutableList())
            val push = PushService(store, gist, { true }, clock = { 123 }, randomCode = { 42 })
            server.enqueue(MockResponse().setResponseCode(503).setHeader("Retry-After", "0"))
            server.enqueue(MockResponse().setResponseCode(201).setBody("creation confirmed without JSON"))

            assertEquals(listOf(PushResult("a", PushError.E2004), PushResult("b", PushError.E2004)), push.pushAll())
            assertEquals(rows, store.rows)
            assertTrue(store.deleteAttempts.isEmpty())
            assertEquals(1, server.requestCount)

            assertEquals(listOf(PushResult("a"), PushResult("b")), push.pushAll())
            assertTrue(store.rows.isEmpty())
            assertEquals(listOf("a", "b"), store.deleteAttempts)
            assertEquals(2, server.requestCount)

            repeat(2) {
                val request = checkNotNull(server.takeRequest(1, TimeUnit.SECONDS))
                assertEquals("POST", request.method)
                assertEquals("/gists", request.path)
                assertEquals("Bearer fake-local-test-token", request.getHeader("Authorization"))
                val json = JSONObject(request.body.readUtf8())
                assertFalse(json.getBoolean("public"))
                assertEquals("SentenceVocab capture batch", json.getString("description"))
                val files = json.getJSONObject("files")
                val filename = files.keys().asSequence().single()
                assertTrue(filename.matches(Regex("svcap-[0-9]{8}-[0-9]{6}-0042\\.json")))
                val payload = JSONObject(files.getJSONObject(filename).getString("content"))
                assertEquals(1, payload.getInt("schema"))
                assertEquals(123L, payload.getLong("pushedAt"))
                val items = payload.getJSONArray("items")
                assertEquals(2, items.length())
                assertEquals("a", items.getJSONObject(0).getString("sentence"))
                assertFalse(items.getJSONObject(0).has("sourceLabel"))
                assertEquals("b", items.getJSONObject(1).getString("sentence"))
            }
            assertNull(server.takeRequest(150, TimeUnit.MILLISECONDS))
        }
    }
}
