package com.sautidesk.network

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

private const val USER = """{"id":"1","email":"a@b.c","full_name":"Sam Owner","role":"owner","new":1}"""

private class MemoryStore(var tokens: Tokens? = null) : SessionStore {
    override fun load() = tokens
    override fun save(tokens: Tokens?) { this.tokens = tokens }
}

class SautiDeskApiTest {
    private val server = MockWebServer()
    @Volatile private var refreshes = 0
    @Volatile private var refreshStatus = 200

    @Before fun start() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when (request.url.encodedPath) {
                "/api/v1/auth/login" -> tokens("fresh")
                "/api/v1/auth/refresh" -> {
                    refreshes++
                    if (refreshStatus == 200) tokens("fresh") else error(refreshStatus, "Session ended")
                }
                "/api/v1/auth/logout" -> error(503, "Busy")
                else -> if (request.headers["Authorization"] == "Bearer fresh") {
                    MockResponse(body = USER)
                } else {
                    error(401, "Expired")
                }
            }
        }
        server.start()
    }

    @After fun stop() = server.close()

    private fun tokens(access: String) =
        MockResponse(body = """{"access_token":"$access","refresh_token":"r2","expires_in":1800}""")

    private fun error(status: Int, message: String) =
        MockResponse(code = status, body = """{"error":{"code":"x","message":"$message","details":null}}""")

    private fun api(store: SessionStore) = SautiDeskApi(server.url("/").toString(), store)

    private suspend fun failure(block: suspend () -> Unit): ApiException =
        try { block(); throw AssertionError("Expected a failure") } catch (e: ApiException) { e }

    @Test fun `signing in saves the session and signing out clears it even if the server fails`() = runBlocking {
        val store = MemoryStore()
        val api = api(store)
        assertFalse(api.signedIn.value)
        api.login("a@b.c", "secret")
        assertTrue(api.signedIn.value)
        assertEquals(Tokens("fresh", "r2"), store.tokens)
        assertEquals("Sam Owner", api.me().fullName)
        api.logout()
        assertFalse(api.signedIn.value)
        assertNull(store.tokens)
    }

    @Test fun `requests that expire together refresh the token once`() = runBlocking {
        val api = api(MemoryStore(Tokens("old", "r1")))
        List(5) { async { api.me() } }.awaitAll()
        assertEquals(1, refreshes)
    }

    @Test fun `a refused refresh signs out`() = runBlocking {
        refreshStatus = 401
        val store = MemoryStore(Tokens("old", "r1"))
        val api = api(store)
        assertEquals("signed_out", failure { api.me() }.code)
        assertFalse(api.signedIn.value)
        assertNull(store.tokens)
    }

    @Test fun `a server or network problem does not sign out`() = runBlocking {
        refreshStatus = 503
        val api = api(MemoryStore(Tokens("old", "r1")))
        assertEquals("Session ended", failure { api.me() }.message)
        server.close()
        assertEquals("offline", failure { api.me() }.code)
        assertTrue(api.signedIn.value)
    }
}
