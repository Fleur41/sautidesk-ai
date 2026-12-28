package com.sautidesk.network

import java.time.LocalTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OpeningHoursTest {
    private fun open(weekday: Int, from: String, to: String) =
        OpeningHours(weekday, LocalTime.parse(from), LocalTime.parse(to))

    @Test fun `the week is summed up in one line`() {
        val week = (0..4).map { open(it, "08:00:00", "18:00:00") }
        assertEquals("Mon–Fri 08:00–18:00", week.summary())
        assertEquals(
            "Mon–Fri 08:00–18:00, Sun 09:00–12:00 and 13:00–15:00",
            (week + open(6, "13:00", "15:00") + open(6, "09:00", "12:00")).summary(),
        )
        assertEquals("Closed all week", emptyList<OpeningHours>().summary())
    }

    @Test fun `impossible hours are explained`() {
        assertNull(listOf(open(0, "13:00", "17:00"), open(0, "08:00", "13:00")).problem())
        assertEquals(
            "Monday: the opening times overlap.",
            listOf(open(0, "12:00", "17:00"), open(0, "08:00", "13:00")).problem(),
        )
        assertEquals(
            "Sunday: the closing time must be after the opening time.",
            listOf(open(6, "17:00", "09:00")).problem(),
        )
    }
}
