package com.sautidesk.network

import java.io.IOException
import java.net.URLEncoder
import java.time.Instant
import java.time.LocalDate
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener

data class Tokens(val access: String, val refresh: String) {
    override fun toString() = "Tokens(hidden)"
}

interface SessionStore {
    fun load(): Tokens?
    fun save(tokens: Tokens?)
}

/** A failed request. [message] can be shown to the user. [status] is 0 if there was no answer. */
class ApiException(val status: Int, val code: String, override val message: String) : Exception(message)

class SautiDeskApi(
    baseUrl: String,
    private val store: SessionStore,
    private val client: OkHttpClient =
        OkHttpClient.Builder().callTimeout(20, TimeUnit.SECONDS).build(),
    private val saved: SavedResponses? = null,
) {
    private val root = baseUrl.trimEnd('/') + "/api/v1"
    private val json = Json { ignoreUnknownKeys = true }
    private val refreshing = Mutex()

    @Volatile private var tokens: Tokens? = store.load()
    private val _signedIn = MutableStateFlow(tokens != null)

    /**
     * One connection for the whole app, open only while a screen is listening. Listen while the
     * screen is visible, so a phone in a pocket does not hold a connection.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    val events: SharedFlow<LiveEvent> = _signedIn
        .flatMapLatest { if (it) reconnectingEvents() else emptyFlow() }
        .shareIn(CoroutineScope(SupervisorJob() + Dispatchers.Default), SharingStarted.WhileSubscribed(5_000))

    /** Turns false when the user signs out or the server no longer accepts the session. */
    val signedIn: StateFlow<Boolean> = _signedIn.asStateFlow()

    private val _savedAt = MutableStateFlow<Instant?>(null)

    /** While the server cannot be reached: when the copy on the screen was saved. Otherwise null. */
    val savedAt: StateFlow<Instant?> = _savedAt.asStateFlow()

    suspend fun login(email: String, password: String) =
        signIn("/auth/login", json.encodeToString(LoginRequest(email, password)))

    suspend fun register(email: String, password: String, fullName: String, businessName: String) =
        signIn("/auth/register", json.encodeToString(RegisterRequest(email, password, fullName, businessName)))

    /** Emails a link that opens the web dashboard. The reply does not tell whether the account exists. */
    suspend fun forgotPassword(email: String) {
        send("POST", "/auth/password/forgot", json.encodeToString(ForgotPasswordRequest(email)))
    }

    suspend fun me(): User = get("/auth/me")

    suspend fun dashboard(): Dashboard = get("/dashboard") { it.copy(liveCalls = emptyList()) }

    suspend fun business(): Business = get("/business")

    suspend fun calls(
        page: Int = 1,
        query: String = "",
        statuses: List<String> = emptyList(),
        customerId: String? = null,
        pageSize: Int? = null,
    ): Page<Call> = get(
        "/calls",
        "page" to page,
        "q" to query.trim(),
        "status" to statuses,
        "customer_id" to customerId,
        "page_size" to pageSize,
    ) { copy -> copy.copy(items = copy.items.filterNot(Call::isLive)) }

    suspend fun call(id: String): Call = get("/calls/$id") { copy -> copy.takeUnless(Call::isLive) }

    /** Lists leave the conversations out; this adds them. */
    suspend fun withConversations(calls: List<Call>): List<Call> = coroutineScope {
        calls.map { async { call(it.id) } }.awaitAll()
    }

    /** Hangs up. The call shows as ended once the phone company confirms it. */
    suspend fun endCall(id: String) { authorized("POST", "/calls/$id/end") }

    /** The agent stops and speaks this line to the caller. */
    suspend fun say(id: String, text: String) {
        authorized("POST", "/calls/$id/say", json.encodeToString(SayRequest(text)))
    }

    suspend fun deleteCall(id: String) {
        authorized("DELETE", "/calls/$id")
        saved?.clear() // Its transcript and summary can be in several answers.
    }

    suspend fun changeBusiness(change: BusinessChange): Business =
        json.decodeFromString(authorized("PATCH", "/business", json.encodeToString(change)))

    suspend fun agent(): Agent = get("/agent")

    /** Applies from the next call. */
    suspend fun changeAgent(change: AgentChange): Agent =
        json.decodeFromString(authorized("PATCH", "/agent", json.encodeToString(change)))

    /** Where callers who need a person are connected. Null removes it. */
    suspend fun setTeamPhone(phone: String?): Agent =
        json.decodeFromString(authorized("PATCH", "/agent", json.encodeToString(TeamPhone(phone))))

    suspend fun openingHours(): List<OpeningHours> = get("/business/hours")

    /** Replaces the whole week. A day without hours is closed. */
    suspend fun setOpeningHours(hours: List<OpeningHours>): List<OpeningHours> =
        json.decodeFromString(authorized("PUT", "/business/hours", json.encodeToString(Week(hours))))

    suspend fun faqs(): List<Faq> = get("/business/faqs")

    /** Changes the question with this [id], or adds one when it is null. */
    suspend fun saveFaq(id: String?, question: String, answer: String) {
        val body = json.encodeToString(FaqDetails(question, answer))
        if (id == null) authorized("POST", "/business/faqs", body) else authorized("PUT", "/business/faqs/$id", body)
    }

    suspend fun deleteFaq(id: String) { authorized("DELETE", "/business/faqs/$id") }

    suspend fun services(includeInactive: Boolean = false): List<Service> =
        get("/services", "include_inactive" to includeInactive)

    /** Changes the service with this [id], or adds one when it is null. */
    suspend fun saveService(id: String?, details: ServiceDetails) {
        val body = json.encodeToString(details)
        if (id == null) authorized("POST", "/services", body) else authorized("PATCH", "/services/$id", body)
    }

    suspend fun offerService(id: String, active: Boolean) {
        authorized("PATCH", "/services/$id", json.encodeToString(ServiceActive(active)))
    }

    suspend fun customers(
        page: Int = 1,
        query: String = "",
        newestFirst: Boolean = false,
        pageSize: Int? = null,
    ): Page<Customer> = get(
        "/customers",
        "page" to page,
        "q" to query.trim(),
        "sort" to if (newestFirst) "-created_at" else "name",
        "page_size" to pageSize,
    )

    suspend fun customer(id: String): Customer = get("/customers/$id")

    /** Changes the customer with this [id], or adds one when it is null. */
    suspend fun saveCustomer(id: String?, details: CustomerDetails): Customer {
        val body = json.encodeToString(details)
        return json.decodeFromString(
            if (id == null) authorized("POST", "/customers", body) else authorized("PATCH", "/customers/$id", body),
        )
    }

    suspend fun appointments(
        page: Int = 1,
        from: Instant? = null,
        before: Instant? = null,
        statuses: List<String> = emptyList(),
        latestFirst: Boolean = false,
        customerId: String? = null,
        pageSize: Int? = null,
    ): Page<Appointment> = get(
        "/appointments",
        "page" to page,
        "starts_from" to from,
        "starts_before" to before,
        "status" to statuses,
        "sort" to if (latestFirst) "-starts_at" else "starts_at",
        "customer_id" to customerId,
        "page_size" to pageSize,
    )

    suspend fun appointment(id: String): Appointment = get("/appointments/$id")

    /** Free start times, never from a saved copy: they may be taken by now. Give [moving] when changing a booking, so its own time counts as free. */
    suspend fun freeTimes(serviceId: String, day: LocalDate, moving: String? = null): List<Instant> = get<Slots>(
        "/appointments/availability", "service_id" to serviceId, "day" to day, "appointment_id" to moving,
    ) { null }.slots

    suspend fun book(new: NewAppointment): Appointment =
        json.decodeFromString(authorized("POST", "/appointments", json.encodeToString(new)))

    suspend fun changeAppointment(id: String, change: AppointmentChange): Appointment =
        json.decodeFromString(authorized("PATCH", "/appointments/$id", json.encodeToString(change)))

    /** Newest first. */
    suspend fun notifications(page: Int = 1): Page<Notification> = get("/notifications", "page" to page)

    suspend fun readNotification(id: String) { authorized("POST", "/notifications/$id/read") }

    suspend fun readAllNotifications() { authorized("POST", "/notifications/read-all") }

    /** Sends push notifications to this phone until signing out. The id comes from Firebase. */
    suspend fun registerDevice(installationId: String) {
        authorized("PUT", "/devices", json.encodeToString(DeviceDetails(installationId)))
    }

    /** The server ends the session on every device. This phone is signed out even if that fails. */
    suspend fun logout() {
        try {
            authorized("POST", "/auth/logout")
        } catch (_: ApiException) {
        } finally {
            setSession(null)
        }
    }

    private suspend fun signIn(path: String, body: String) =
        setSession(json.decodeFromString<TokenResponse>(send("POST", path, body)))

    private fun setSession(response: TokenResponse?) {
        tokens = response?.let { Tokens(it.accessToken, it.refreshToken) }
        store.save(tokens)
        if (tokens == null) {
            saved?.clear()
            _savedAt.value = null
        }
        _signedIn.value = tokens != null
    }

    /**
     * Leaves out parameters that are null or empty, and repeats the name for each item of a list.
     * Without an answer it returns the last one, after [fromCopy] took out what is only true at the
     * time. Null means that a copy is of no use.
     */
    private suspend inline fun <reified T> get(
        path: String,
        vararg parameters: Pair<String, Any?>,
        fromCopy: (T) -> T? = { it },
    ): T {
        val query = parameters
            .flatMap { (name, value) -> (value as? List<*> ?: listOf(value)).map { name to it?.toString() } }
            .filterNot { (_, value) -> value.isNullOrEmpty() }
            .joinToString("&") { (name, value) -> "$name=${URLEncoder.encode(value, "UTF-8")}" }
        val key = path + parameters.filterNot { (name, _) -> name in MOMENTS }
        val round = saved?.round ?: 0
        val text = try {
            authorized("GET", if (query.isEmpty()) path else "$path?$query")
        } catch (error: ApiException) {
            if (error.status !in UNREACHABLE) throw error
            val copy = withContext(Dispatchers.IO) { saved?.read(key) } ?: throw error
            val value = try {
                fromCopy(json.decodeFromString<T>(copy.text))
            } catch (_: SerializationException) {
                null // Saved by an older version of the app.
            } ?: throw error
            _savedAt.value = copy.at
            return value
        }
        _savedAt.value = null
        // Searches are left out: there would be one for every letter typed.
        if (parameters.none { (name, value) -> name == "q" && value != "" }) {
            withContext(Dispatchers.IO) { saved?.write(key, text, round) }
        }
        return json.decodeFromString(text)
    }

    private suspend fun authorized(method: String, path: String, body: String? = null): String {
        val used = tokens?.access ?: throw signedOut()
        return try {
            send(method, path, body, used)
        } catch (error: ApiException) {
            if (error.status != 401) throw error
            send(method, path, body, refresh(used))
        }
    }

    /** Several requests can fail together when a token expires. Only the first one refreshes it. */
    private suspend fun refresh(rejected: String): String = refreshing.withLock {
        val current = tokens ?: throw signedOut()
        if (current.access != rejected) return current.access
        val body = json.encodeToString(RefreshRequest(current.refresh))
        try {
            setSession(json.decodeFromString<TokenResponse>(send("POST", "/auth/refresh", body)))
        } catch (error: ApiException) {
            // Being offline must not sign anyone out. Only a refusal does.
            if (error.status == 401 || error.status == 403) {
                setSession(null)
                throw signedOut()
            }
            throw error
        }
        tokens?.access ?: throw signedOut()
    }

    private suspend fun send(
        method: String,
        path: String,
        body: String? = null,
        token: String? = null,
    ): String {
        val content = (body ?: "").toRequestBody("application/json".toMediaType())
        val request = Request.Builder()
            .url(root + path)
            .method(method, if (method == "GET") null else content)
            .apply { if (token != null) header("Authorization", "Bearer $token") }
            .build()
        val (status, text) = try {
            runInterruptible(Dispatchers.IO) {
                client.newCall(request).execute().use { it.code to it.body.string() }
            }
        } catch (_: IOException) {
            throw ApiException(0, "offline", "Can't reach SautiDesk. Check your connection and try again.")
        }
        if (status in 200..299) return text
        throw try {
            val error = json.decodeFromString<ErrorBody>(text).error
            // For a refused field, the first detail says what is wrong with it.
            val detail = ((error.details as? JsonArray)?.firstOrNull() as? JsonObject)?.get("message")
            val message = detail?.jsonPrimitive?.content?.removePrefix("Value error, ") ?: error.message
            ApiException(status, error.code, message)
        } catch (_: SerializationException) {
            ApiException(status, "unexpected", "Something went wrong. Please try again.")
        }
    }

    private fun reconnectingEvents(): Flow<LiveEvent> = flow {
        var failures = 0
        while (true) {
            val used = tokens?.access ?: return@flow
            try {
                socket(used).collect { event ->
                    if (event == LiveEvent.Connected) failures = 0
                    emit(event)
                }
            } catch (closed: SocketClosed) {
                if (closed.code == UNAUTHORIZED) {
                    try {
                        refresh(used)
                    } catch (_: ApiException) {
                        // Refused: signedIn turned false and this stops. Offline: try again below.
                    }
                }
            }
            delay(minOf(1_000L shl minOf(failures++, 5), 30_000L))
        }
    }

    private class SocketClosed(val code: Int) : Exception()

    /** One connection. It always ends with [SocketClosed]. */
    private fun socket(token: String): Flow<LiveEvent> = callbackFlow {
        val listener = object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                webSocket.send(JsonObject(mapOf("token" to JsonPrimitive(token))).toString())
            }
            override fun onMessage(webSocket: WebSocket, text: String) {
                parseEvent(text)?.let(::trySend)
            }
            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(1000, null)
                close(SocketClosed(code))
            }
            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                close(SocketClosed(0))
            }
        }
        val socket = client.newBuilder().pingInterval(25, TimeUnit.SECONDS).build()
            .newWebSocket(Request.Builder().url("$root/live").build(), listener)
        awaitClose { socket.cancel() }
    }

    private fun parseEvent(text: String): LiveEvent? {
        val event = json.parseToJsonElement(text).jsonObject
        val data = event["data"] as? JsonObject
        fun field(name: String) = data?.get(name)?.jsonPrimitive?.content.orEmpty()
        return when (event["type"]?.jsonPrimitive?.content) {
            "ready" -> LiveEvent.Connected
            "call.updated" -> LiveEvent.CallChanged(field("id"))
            "call.deleted" -> LiveEvent.CallDeleted(field("id")).also { saved?.clear() }
            "call.message" -> LiveEvent.Message(field("call_id"), json.decodeFromJsonElement(data!!))
            "appointment.updated" -> LiveEvent.AppointmentChanged
            "notification.created" -> LiveEvent.NotificationCreated
            else -> null
        }
    }

    private fun signedOut() = ApiException(401, "signed_out", "Please sign in again.")
}

/** No answer at all, or one from the host while the server is down or starting. */
private val UNREACHABLE = setOf(0, 502, 503, 504)

/** These change with the clock, and the answer is still "the upcoming ones". */
private val MOMENTS = setOf("starts_from", "starts_before")

private const val UNAUTHORIZED = 4401 // The close code for an expired token.
