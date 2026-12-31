package com.sautidesk.designsystem

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

// Times are shown in the business's timezone, wherever the phone is.
private val clock = DateTimeFormatter.ofPattern("HH:mm", Locale.ENGLISH)
private val fullDay = DateTimeFormatter.ofPattern("EEEE, d MMM yyyy", Locale.ENGLISH)
private val shortDay = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)

/** "question_answered" becomes "Question answered". */
fun label(code: String) = code.replace('_', ' ').replaceFirstChar(Char::uppercase)

fun clockTime(time: Instant, zone: ZoneId): String = clock.format(time.atZone(zone))

fun dayAndTime(time: Instant, zone: ZoneId): String =
    "${shortDay.format(time.atZone(zone))}, ${clockTime(time, zone)}"

fun dayName(day: LocalDate, today: LocalDate): String = when (day) {
    today -> "Today · "
    today.plusDays(1) -> "Tomorrow · "
    today.minusDays(1) -> "Yesterday · "
    else -> ""
} + fullDay.format(day)

fun timeAgo(time: Instant, now: Instant): String {
    val minutes = Duration.between(time, now).toMinutes()
    return when {
        minutes < 1 -> "just now"
        minutes < 60 -> "$minutes min ago"
        minutes < 48 * 60 -> "${minutes / 60} h ago"
        else -> "${minutes / (24 * 60)} days ago"
    }
}

/** 137 becomes "02:17". */
fun duration(seconds: Long): String {
    val total = seconds.coerceAtLeast(0)
    val rest = "%02d:%02d".format(Locale.ENGLISH, total / 60 % 60, total % 60)
    return if (total >= 3600) "${total / 3600}:$rest" else rest
}

fun languageName(code: String) = if (code == "sw") "Kiswahili" else "English"

/** "Grace Wanjiku" becomes "GW". A phone number has none. */
fun initials(name: String): String {
    val words = name.split(' ').filter { it.firstOrNull()?.isLetter() == true }
    return listOfNotNull(words.firstOrNull(), words.drop(1).lastOrNull()).joinToString("") { it.take(1).uppercase() }
}
