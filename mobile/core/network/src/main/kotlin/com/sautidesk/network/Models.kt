package com.sautidesk.network

import java.time.Instant
import java.time.OffsetDateTime
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonElement

/** The API's times carry an offset, such as "2026-12-29T08:00:00+03:00". */
internal object TimeSerializer : KSerializer<Instant> {
    override val descriptor = PrimitiveSerialDescriptor("Time", PrimitiveKind.STRING)
    override fun deserialize(decoder: Decoder): Instant = OffsetDateTime.parse(decoder.decodeString()).toInstant()
    override fun serialize(encoder: Encoder, value: Instant) = encoder.encodeString(value.toString())
}

internal typealias Time = @Serializable(with = TimeSerializer::class) Instant

/** Something with its own ID, so a list can tell its rows apart. */
interface Item {
    val id: String
}

@Serializable
data class Page<T : Item>(
    val items: List<T>,
    val total: Int,
    val page: Int,
    @SerialName("page_size") val pageSize: Int,
) {
    val hasMore get() = page * pageSize < total
}

/** The first [count] pages as one, to refresh a list without shortening it. */
suspend fun <T : Item> firstPages(count: Int, fetch: suspend (page: Int) -> Page<T>): Page<T> {
    var result = fetch(1)
    while (result.page < count && result.hasMore) result += fetch(result.page + 1)
    return result
}

/** Adds the [next] page. Lists can shift between requests, so an item may arrive twice. */
operator fun <T : Item> Page<T>.plus(next: Page<T>) = next.copy(items = (items + next.items).distinctBy { it.id })

@Serializable
data class User(
    val id: String,
    val email: String,
    @SerialName("full_name") val fullName: String,
    val role: String,
)

@Serializable
data class Metric(val today: Int, val yesterday: Int)

@Serializable
data class Business(
    val name: String,
    val timezone: String,
    val currency: String,
    @SerialName("twilio_number") val phoneNumber: String? = null,
    @SerialName("notify_calls") val notifyCalls: Boolean = true,
    @SerialName("notify_bookings") val notifyBookings: Boolean = true,
)

/** What is left null stays as it is, here and in [AgentChange]. */
@Serializable
data class BusinessChange(
    @SerialName("notify_calls") val notifyCalls: Boolean? = null,
    @SerialName("notify_bookings") val notifyBookings: Boolean? = null,
)

@Serializable
data class Agent(
    val enabled: Boolean,
    @SerialName("agent_name") val name: String,
    /** Empty means the standard greeting. */
    val greeting: String,
    @SerialName("greeting_sw") val greetingSw: String,
    @SerialName("default_language") val firstLanguage: String,
    @SerialName("kiswahili_enabled") val kiswahili: Boolean,
    /** default, aoede or joanna. */
    val voice: String,
    val knowledge: String,
    @SerialName("escalation_phone") val teamPhone: String? = null,
)

@Serializable
data class AgentChange(
    val enabled: Boolean? = null,
    @SerialName("agent_name") val name: String? = null,
    val greeting: String? = null,
    @SerialName("greeting_sw") val greetingSw: String? = null,
    @SerialName("default_language") val firstLanguage: String? = null,
    @SerialName("kiswahili_enabled") val kiswahili: Boolean? = null,
    val voice: String? = null,
    val knowledge: String? = null,
)

@Serializable
data class Faq(val id: String, val question: String, val answer: String)

@Serializable
data class Customer(
    override val id: String,
    val name: String = "",
    val phone: String,
    val email: String? = null,
    val language: String = "en",
    val notes: String = "",
    @SerialName("created_at") val createdAt: Time? = null,
    /** Only filled in by [SautiDeskApi.customers] and [SautiDeskApi.customer], like [lastCallAt]. */
    @SerialName("total_calls") val totalCalls: Int = 0,
    @SerialName("last_call_at") val lastCallAt: Time? = null,
) : Item {
    val displayName get() = name.ifBlank { phone }
}

/** Without defaults, so that emptied fields are sent too and clear the old value. */
@Serializable
data class CustomerDetails(
    val name: String,
    val phone: String,
    val email: String?,
    val language: String,
    val notes: String,
)

@Serializable
data class Call(
    override val id: String,
    @SerialName("from_number") val fromNumber: String,
    val status: String,
    val summary: String? = null,
    val outcome: String? = null,
    val customer: Customer? = null,
    val language: String = "en",
    @SerialName("started_at") val startedAt: Time,
    @SerialName("ended_at") val endedAt: Time? = null,
    @SerialName("duration_seconds") val durationSeconds: Int? = null,
    @SerialName("escalation_reason") val escalationReason: String? = null,
    /** Only filled in by [SautiDeskApi.call]. */
    val messages: List<CallMessage> = emptyList(),
    val actions: List<CallAction> = emptyList(),
) : Item {
    val isLive get() = endedAt == null
    val callerName get() = customer?.displayName ?: fromNumber

    /** Adds a live line, or replaces it: a line is sent again when the caller interrupts it. */
    fun withMessage(message: CallMessage): Call {
        val known = messages.any { it.id == message.id }
        return copy(
            messages = if (known) {
                messages.map { if (it.id == message.id) message.copy(createdAt = it.createdAt) else it }
            } else {
                messages + message
            },
        )
    }

    /** Keeps the lines that arrived live while this copy was on its way. IDs follow the conversation. */
    fun withNewerLinesOf(shown: Call?): Call {
        val last = messages.lastOrNull()?.id ?: 0
        return copy(messages = messages + shown?.messages.orEmpty().filter { it.id > last })
    }
}

@Serializable
data class CallMessage(
    val id: Long,
    /** caller, agent or staff. */
    val role: String,
    val text: String,
    val interrupted: Boolean = false,
    @SerialName("created_at") val createdAt: Time = Instant.now(), // Live lines arrive without one.
)

@Serializable
data class CallAction(val id: Long, val tool: String, val succeeded: Boolean)

@Serializable
data class Service(
    val id: String,
    val name: String,
    @SerialName("duration_minutes") val durationMinutes: Int,
    val price: String? = null,
    val active: Boolean = true,
)

/** Without defaults, so that an empty price is sent as null and clears it. */
@Serializable
data class ServiceDetails(
    val name: String,
    @SerialName("duration_minutes") val durationMinutes: Int,
    val price: String?,
)

@Serializable
data class Appointment(
    override val id: String,
    val customer: Customer,
    val service: Service,
    @SerialName("call_id") val callId: String? = null,
    @SerialName("starts_at") val startsAt: Time,
    @SerialName("ends_at") val endsAt: Time,
    /** pending, confirmed, completed, cancelled or no_show. */
    val status: String,
    val source: String,
    val notes: String = "",
    @SerialName("updated_at") val updatedAt: Time,
) : Item {
    /** Only these can still be moved or cancelled. */
    val isActive get() = status == "pending" || status == "confirmed"
}

@Serializable
data class NewAppointment(
    @SerialName("customer_id") val customerId: String,
    @SerialName("service_id") val serviceId: String,
    @SerialName("starts_at") val startsAt: Time,
    val status: String,
    val notes: String,
)

/** What is left null stays as it is. [expectedUpdatedAt] refuses to overwrite a newer change. */
@Serializable
data class AppointmentChange(
    @SerialName("expected_updated_at") val expectedUpdatedAt: Time,
    @SerialName("service_id") val serviceId: String? = null,
    @SerialName("starts_at") val startsAt: Time? = null,
    val status: String? = null,
    val notes: String? = null,
)

/** Something that just happened on the server. */
sealed interface LiveEvent {
    /** Sent after every (re)connection: something may have been missed. */
    data object Connected : LiveEvent
    data class CallChanged(val id: String) : LiveEvent
    data class CallDeleted(val id: String) : LiveEvent
    data class Message(val callId: String, val message: CallMessage) : LiveEvent
    data object AppointmentChanged : LiveEvent
    data object NotificationCreated : LiveEvent
}

@Serializable
internal data class Slots(val slots: List<Time>)

@Serializable
internal data class TeamPhone(@SerialName("escalation_phone") val phone: String?)

@Serializable
internal data class ServiceActive(val active: Boolean)

@Serializable
internal data class FaqDetails(val question: String, val answer: String)

@Serializable
internal data class Week(val hours: List<OpeningHours>)

@Serializable
internal data class DeviceDetails(@SerialName("installation_id") val installationId: String)

@Serializable
internal data class SayRequest(val text: String)

@Serializable
data class Dashboard(
    @SerialName("agent_online") val agentOnline: Boolean,
    @SerialName("agent_name") val agentName: String,
    @SerialName("answered_calls") val answeredCalls: Metric,
    @SerialName("missed_calls") val missedCalls: Metric,
    @SerialName("bookings_made") val bookingsMade: Metric,
    @SerialName("upcoming_this_week") val upcomingThisWeek: Int,
    @SerialName("live_calls") val liveCalls: List<Call>,
    @SerialName("recent_calls") val recentCalls: List<Call>,
    @SerialName("unread_notifications") val unreadNotifications: Int,
)

/** An alert for the team. It is read for everyone once one person has read it. */
@Serializable
data class Notification(
    override val id: String,
    val type: String,
    val title: String,
    val body: String,
    private val data: Map<String, String> = emptyMap(),
    @SerialName("read_at") val readAt: Time? = null,
    @SerialName("created_at") val createdAt: Time,
) : Item {
    val unread get() = readAt == null
    val callId get() = data["call_id"]
    val appointmentId get() = data["appointment_id"]
}

@Serializable
internal data class ForgotPasswordRequest(val email: String)

@Serializable
internal data class LoginRequest(val email: String, val password: String)

@Serializable
internal data class RegisterRequest(
    val email: String,
    val password: String,
    @SerialName("full_name") val fullName: String,
    @SerialName("business_name") val businessName: String,
)

@Serializable
internal data class RefreshRequest(@SerialName("refresh_token") val refreshToken: String)

@Serializable
internal data class TokenResponse(
    @SerialName("access_token") val accessToken: String,
    @SerialName("refresh_token") val refreshToken: String,
)

@Serializable
internal data class ErrorBody(val error: Detail) {
    @Serializable
    data class Detail(val code: String, val message: String, val details: JsonElement? = null)
}
