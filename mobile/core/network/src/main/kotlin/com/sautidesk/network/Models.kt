package com.sautidesk.network

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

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
data class Customer(val id: String, val name: String? = null, val phone: String? = null)

@Serializable
data class Call(
    val id: String,
    @SerialName("from_number") val fromNumber: String,
    val status: String,
    val summary: String? = null,
    val outcome: String? = null,
    val customer: Customer? = null,
)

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
)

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
    data class Detail(val code: String, val message: String)
}
