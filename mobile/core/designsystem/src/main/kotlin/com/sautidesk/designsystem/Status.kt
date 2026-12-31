package com.sautidesk.designsystem

import androidx.compose.ui.graphics.Color

/** How a call can have ended, with the names we show. */
val FINISHED_CALLS = mapOf(
    "completed" to "Completed",
    "missed" to "Missed",
    "escalated" to "Needs a person",
    "failed" to "Dropped",
)

fun callStatus(status: String) = FINISHED_CALLS[status] ?: label(status)

fun bookingStatus(status: String) = if (status == "no_show") "Did not come" else label(status)

fun bookingColor(status: String): Color = when (status) {
    "pending" -> SautiColors.Amber
    "cancelled", "no_show" -> SautiColors.Muted
    else -> SautiColors.Teal
}
