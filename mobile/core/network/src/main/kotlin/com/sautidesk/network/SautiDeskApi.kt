package com.sautidesk.network

import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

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
) {
    private val root = baseUrl.trimEnd('/') + "/api/v1"
    private val json = Json { ignoreUnknownKeys = true }
    private val refreshing = Mutex()

    @Volatile private var tokens: Tokens? = store.load()
    private val _signedIn = MutableStateFlow(tokens != null)

    /** Turns false when the user signs out or the server no longer accepts the session. */
    val signedIn: StateFlow<Boolean> = _signedIn.asStateFlow()

    suspend fun login(email: String, password: String) =
        signIn("/auth/login", json.encodeToString(LoginRequest(email, password)))

    suspend fun register(email: String, password: String, fullName: String, businessName: String) =
        signIn("/auth/register", json.encodeToString(RegisterRequest(email, password, fullName, businessName)))

    suspend fun me(): User = json.decodeFromString(authorized("GET", "/auth/me"))

    suspend fun dashboard(): Dashboard = json.decodeFromString(authorized("GET", "/dashboard"))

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
        _signedIn.value = tokens != null
    }

    private suspend fun authorized(method: String, path: String): String {
        val used = tokens?.access ?: throw signedOut()
        return try {
            send(method, path, token = used)
        } catch (error: ApiException) {
            if (error.status != 401) throw error
            send(method, path, token = refresh(used))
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
            ApiException(status, error.code, error.message)
        } catch (_: SerializationException) {
            ApiException(status, "unexpected", "Something went wrong. Please try again.")
        }
    }

    private fun signedOut() = ApiException(401, "signed_out", "Please sign in again.")
}
