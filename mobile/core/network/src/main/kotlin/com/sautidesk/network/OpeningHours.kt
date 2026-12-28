package com.sautidesk.network

import java.time.DayOfWeek
import java.time.LocalTime
import java.time.format.TextStyle
import java.util.Locale
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

internal object ClockSerializer : KSerializer<LocalTime> {
    override val descriptor = PrimitiveSerialDescriptor("Clock", PrimitiveKind.STRING)
    override fun deserialize(decoder: Decoder): LocalTime = LocalTime.parse(decoder.decodeString())
    override fun serialize(encoder: Encoder, value: LocalTime) = encoder.encodeString(value.toString())
}

/** One stretch of opening time. A day with a lunch break has two. */
@Serializable
data class OpeningHours(
    /** Monday is 0. */
    val weekday: Int,
    @SerialName("opens_at") @Serializable(with = ClockSerializer::class) val opens: LocalTime,
    @SerialName("closes_at") @Serializable(with = ClockSerializer::class) val closes: LocalTime,
)

private fun name(weekday: Int, style: TextStyle) = DayOfWeek.of(weekday + 1).getDisplayName(style, Locale.ENGLISH)

fun weekdayName(weekday: Int): String = name(weekday, TextStyle.FULL)

/** What is wrong with the week, in words, or null. The server checks the same rules. */
fun List<OpeningHours>.problem(): String? {
    groupBy { it.weekday }.toSortedMap().forEach { (weekday, day) ->
        val ordered = day.sortedBy { it.opens }
        if (ordered.any { it.closes <= it.opens }) {
            return "${weekdayName(weekday)}: the closing time must be after the opening time."
        }
        if (ordered.zipWithNext().any { (a, b) -> b.opens < a.closes }) {
            return "${weekdayName(weekday)}: the opening times overlap."
        }
    }
    return null
}

/** The week in one line, such as "Mon–Fri 08:00–18:00, Sat 09:00–13:00". */
fun List<OpeningHours>.summary(): String {
    if (isEmpty()) return "Closed all week"
    val times = (0..6).map { weekday ->
        filter { it.weekday == weekday }.sortedBy { it.opens }.joinToString(" and ") { "${it.opens}–${it.closes}" }
    }
    val parts = mutableListOf<String>()
    var first = 0
    while (first < 7) {
        var last = first
        while (last < 6 && times[last + 1] == times[first]) last++
        if (times[first].isNotEmpty()) {
            val days = listOf(first, last).distinct().joinToString("–") { name(it, TextStyle.SHORT) }
            parts += "$days ${times[first]}"
        }
        first = last + 1
    }
    return parts.joinToString(", ")
}
