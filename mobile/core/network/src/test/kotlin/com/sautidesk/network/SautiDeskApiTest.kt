package com.sautidesk.network

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

private const val USER = """{"id":"1","email":"a@b.c","full_name":"Sam Owner","role":"owner","new":1}"""

private class MemoryStore(var tokens: Tokens? = null) : SessionStore {
    override fun load() = tokens
    override fun save(tokens: Tokens?) { this.tokens = tokens }
}

class SautiDeskApiTest {
    private val server = MockWebServer()
    @Volatile private var refreshes = 0
    @Volatile private var refreshStatus = 200
    @Volatile private var down = false
    @Volatile private var query: String? = null
    @get:Rule val folder = TemporaryFolder()
    @Volatile private var body: String? = null
    @Volatile private var sent: String? = null
    private val together = CountDownLatch(2)

    @Before fun start() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = if (down) error(503, "Down") else answer(request)

            private fun answer(request: RecordedRequest): MockResponse = when (request.url.encodedPath) {
                "/api/v1/auth/login" -> tokens("fresh")
                "/api/v1/auth/refresh" -> {
                    refreshes++
                    if (refreshStatus == 200) tokens("fresh") else error(refreshStatus, "Session ended")
                }
                "/api/v1/live" -> MockResponse.Builder().webSocketUpgrade(LiveServer).build()
                "/api/v1/calls" -> {
                    query = request.url.encodedQuery
                    val page = request.url.queryParameter("page")!!.toInt()
                    MockResponse(body = """{"items":[${CALL.replace("ID", "c$page")}],"total":3,"page":$page,"page_size":1}""")
                }
                "/api/v1/appointments/a1" -> {
                    body = request.body?.utf8()
                    MockResponse(code = 422, body = REFUSED)
                }
                "/api/v1/customers", "/api/v1/customers/p1", "/api/v1/devices" -> {
                    sent = "${request.method} ${request.url.encodedPath.removePrefix("/api/v1")}"
                    body = request.body?.utf8()
                    MockResponse(body = CUSTOMER)
                }
                "/api/v1/calls/c1", "/api/v1/calls/c2" -> {
                    // Answers only once both have been asked for.
                    together.countDown()
                    if (together.await(5, TimeUnit.SECONDS)) {
                        MockResponse(body = CALL.replace("ID", request.url.pathSegments.last()))
                    } else {
                        error(504, "One at a time")
                    }
                }
                "/api/v1/notifications" -> MockResponse(body = """{"items":[$ALERT],"total":1,"page":1,"page_size":20}""")
                "/api/v1/notifications/n1/read", "/api/v1/notifications/read-all" -> {
                    sent = "${request.method} ${request.url.encodedPath.removePrefix("/api/v1")}"
                    MockResponse(code = 204)
                }
                "/api/v1/calls/c9" -> MockResponse(code = 204)
                "/api/v1/appointments/availability" -> MockResponse(body = """{"slots":["2027-01-04T10:00:00+03:00"]}""")
                "/api/v1/appointments" -> MockResponse(body = """{"items":[],"total":0,"page":1,"page_size":20}""")
                "/api/v1/agent" -> {
                    body = request.body?.utf8()
                    MockResponse(body = AGENT)
                }
                "/api/v1/auth/password/forgot" -> {
                    body = request.body?.utf8()
                    MockResponse(code = 202, body = "null")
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

    @Test fun `lists send only the filters in use and join their pages`() = runBlocking {
        val api = api(MemoryStore(Tokens("fresh", "r1")))
        val pages = firstPages(2) { api.calls(it, "a&b", listOf("missed", "failed")) }
        assertEquals(listOf("c1", "c2"), pages.items.map { it.id })
        assertTrue(pages.hasMore)
        assertEquals("page=2&q=a%26b&status=missed&status=failed", query)
        assertEquals(Instant.parse("2026-12-29T05:00:00Z"), pages.items[0].startedAt)
        api.calls()
        assertEquals("page=1", query)
    }

    @Test fun `a change sends only what changed and explains a refused field`() = runBlocking {
        val api = api(MemoryStore(Tokens("fresh", "r1")))
        val change = AppointmentChange(Instant.parse("2026-12-28T10:00:00.123456Z"), notes = "")
        assertEquals("Too long.", failure { api.changeAppointment("a1", change) }.message)
        assertEquals("""{"expected_updated_at":"2026-12-28T10:00:00.123456Z","notes":""}""", body)
    }

    @Test fun `conversations load at the same time and keep their order`() = runBlocking {
        val api = api(MemoryStore(Tokens("fresh", "r1")))
        val listed = listOf("c1", "c2").map { Call(it, "+1", "in_progress", startedAt = Instant.EPOCH) }
        assertEquals(listOf("c1", "c2"), api.withConversations(listed).map { it.id })
    }

    @Test fun `notifications say what they are about and can be read`() = runBlocking {
        val api = api(MemoryStore(Tokens("fresh", "r1")))
        val alert = api.notifications().items.single()
        assertEquals(listOf(true, "c1", null), listOf(alert.unread, alert.callId, alert.appointmentId))
        api.readNotification(alert.id)
        assertEquals("POST /notifications/n1/read", sent)
        api.readAllNotifications()
        assertEquals("POST /notifications/read-all", sent)
    }

    @Test fun `registers the phone for notifications`() = runBlocking {
        api(MemoryStore(Tokens("fresh", "r"))).registerDevice("abc")
        assertEquals("PUT /devices", sent)
        assertEquals("""{"installation_id":"abc"}""", body)
    }

    @Test fun `saving a customer adds or changes them and clears an emptied field`() = runBlocking {
        val api = api(MemoryStore(Tokens("fresh", "r1")))
        val details = CustomerDetails("Amina", "0700555101", email = null, language = "sw", notes = "")
        val saved = api.saveCustomer(null, details)
        assertEquals("POST /customers", sent)
        assertEquals("""{"name":"Amina","phone":"0700555101","email":null,"language":"sw","notes":""}""", body)
        assertEquals(3, saved.totalCalls)
        api.saveCustomer(saved.id, details)
        assertEquals("PATCH /customers/p1", sent)
    }

    private fun offlineApi() = SautiDeskApi(
        server.url("/").toString(), MemoryStore(Tokens("fresh", "r1")), saved = SavedResponses(folder.root),
    )

    @Test fun `without a connection the last answer is shown and marked`() = runBlocking {
        val api = offlineApi()
        api.calls(statuses = listOf("missed"))
        api.calls(query = "amina")
        api.me()
        assertNull(api.savedAt.value)
        down = true
        assertEquals("Sam Owner", api.me().fullName)
        assertTrue(api.savedAt.value != null)
        assertEquals(503, failure { api.calls(query = "amina") }.status)
        assertEquals(503, failure { api.calls(statuses = listOf("failed")) }.status)
        down = false
        api.me()
        assertNull(api.savedAt.value)
        server.close()
        assertEquals("Sam Owner", api.me().fullName)
    }

    @Test fun `a saved copy never shows a call as live or a time as free`() = runBlocking {
        val api = offlineApi()
        val day = LocalDate.of(2027, 1, 4)
        assertEquals(1, api.calls().items.size)
        assertEquals(1, api.freeTimes("s1", day).size)
        together.countDown()
        api.call("c1")
        api.appointments(from = Instant.EPOCH)
        down = true
        assertEquals(emptyList<Call>(), api.calls().items)
        assertEquals(503, failure { api.call("c1") }.status)
        assertEquals(503, failure { api.freeTimes("s1", day) }.status)
        // "From now on" is the same question a moment later.
        assertEquals(0, api.appointments(from = Instant.now()).total)
    }

    @Test fun `signing out and deleting a call erase the saved answers`() = runBlocking {
        val api = offlineApi()
        api.me()
        assertEquals(1, folder.root.list()!!.size)
        api.deleteCall("c9")
        assertEquals(0, folder.root.list()!!.size)
        api.me()
        api.logout()
        assertEquals(0, folder.root.list()!!.size)
    }

    @Test fun `saved answers are limited, expire, and do not return after being erased`() {
        val saved = SavedResponses(folder.root, limit = 2)
        listOf("a", "b", "c").forEachIndexed { index, key ->
            saved.write(key, key, saved.round)
            folder.root.listFiles()!!.maxBy { it.lastModified() }.setLastModified(System.currentTimeMillis() - 60_000 + index * 1_000)
        }
        assertEquals(listOf(null, "b", "c"), listOf("a", "b", "c").map { saved.read(it)?.text })
        folder.root.listFiles()!!.forEach { it.setLastModified(System.currentTimeMillis() - Duration.ofDays(8).toMillis()) }
        assertNull(saved.read("c"))
        saved.prune()
        assertEquals(0, folder.root.list()!!.size)
        val before = saved.round
        saved.clear()
        saved.write("late", "late", before)
        assertNull(saved.read("late"))
    }

    @Test fun `a reset link can be asked for without signing in`() = runBlocking {
        val api = api(MemoryStore())
        api.forgotPassword("a@b.c")
        assertEquals("""{"email":"a@b.c"}""", body)
        assertFalse(api.signedIn.value)
    }

    @Test fun `clearing the team's number sends null and other changes leave it out`() = runBlocking {
        val api = api(MemoryStore(Tokens("fresh", "r1")))
        api.setTeamPhone(null)
        assertEquals("""{"escalation_phone":null}""", body)
        api.changeAgent(AgentChange(greeting = "", kiswahili = false))
        assertEquals("""{"greeting":"","kiswahili_enabled":false}""", body)
    }

    @Test fun `live lines replace their earlier version and survive a refresh`() {
        fun line(id: Long, text: String) = CallMessage(id, "agent", text)
        val listed = Call("c1", "+1", "in_progress", startedAt = Instant.EPOCH)
        val shown = listed.withMessage(line(1, "Hello")).withMessage(line(2, "How can")).withMessage(line(2, "How"))
        assertEquals(listOf("Hello", "How"), shown.messages.map { it.text })
        val fetched = listed.copy(messages = listOf(line(1, "Hello!")))
        assertEquals(listOf("Hello!", "How"), fetched.withNewerLinesOf(shown).messages.map { it.text })
        assertEquals(fetched, fetched.withNewerLinesOf(null))
    }

    @Test fun `live events renew an expired token and carry on`() = runBlocking {
        val api = api(MemoryStore(Tokens("old", "r1")))
        val events = withTimeout(10_000) { api.events.take(3).toList() }
        assertEquals(1, refreshes)
        assertEquals(LiveEvent.Connected, events[0])
        assertEquals("Hello", (events[1] as LiveEvent.Message).message.text)
        assertEquals(LiveEvent.CallChanged("c1"), events[2])
    }
}

private const val CALL =
    """{"id":"ID","from_number":"+1","status":"missed","started_at":"2026-12-29T08:00:00+03:00","customer":null}"""
private const val ALERT =
    """{"id":"n1","type":"missed_call","title":"Missed call","body":"+1","data":{"call_id":"c1"},"read_at":null,"created_at":"2026-12-29T08:00:00+03:00"}"""
private const val CUSTOMER =
    """{"id":"p1","name":"Amina","phone":"+254700555101","email":null,"language":"sw","notes":"","total_calls":3,"last_call_at":null}"""
private const val AGENT =
    """{"enabled":true,"agent_name":"Sauti","greeting":"","greeting_sw":"","default_language":"en","kiswahili_enabled":true,"voice":"default","knowledge":""}"""
private const val REFUSED =
    """{"error":{"code":"validation_error","message":"Invalid.","details":[{"field":"notes","message":"Value error, Too long."}]}}"""

private object LiveServer : WebSocketListener() {
    override fun onMessage(webSocket: WebSocket, text: String) {
        if (text != """{"token":"fresh"}""") {
            webSocket.close(4401, null)
            return
        }
        webSocket.send("""{"type":"ready","data":{}}""")
        webSocket.send("""{"type":"ping","data":{}}""")
        webSocket.send("""{"type":"call.message","data":{"call_id":"c1","id":7,"role":"agent","text":"Hello","interrupted":false}}""")
        webSocket.send("""{"type":"call.updated","data":{"id":"c1"}}""")
    }

    override fun onClosing(webSocket: WebSocket, code: Int, reason: String) { webSocket.close(1000, null) }
}
