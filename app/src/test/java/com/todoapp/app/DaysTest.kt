package com.todoapp.app

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Calendar

class DaysTest {

    @Test
    fun offsetMovesAcrossMonthAndYearBoundaries() {
        assertEquals("2027-01-01", Days.offset("2026-12-31", 1))
        assertEquals("2026-12-31", Days.offset("2027-01-01", -1))
    }

    @Test
    fun offsetHandlesLeapDay() {
        assertEquals("2024-02-29", Days.offset("2024-02-28", 1))
        assertEquals("2024-03-01", Days.offset("2024-02-29", 1))
    }

    @Test
    fun calendarOfResetsTimeToStartOfDay() {
        val calendar = Days.calendarOf("2026-12-06")

        assertEquals(0, calendar.get(Calendar.HOUR_OF_DAY))
        assertEquals(0, calendar.get(Calendar.MINUTE))
        assertEquals(0, calendar.get(Calendar.SECOND))
        assertEquals(0, calendar.get(Calendar.MILLISECOND))
    }

    @Test
    fun millisAddsMinutesFromStartOfDay() {
        val start = Days.calendarOf("2026-12-06").timeInMillis

        assertEquals(start + 90 * 60_000L, Days.millis("2026-12-06", 90))
    }

    @Test
    fun weekdayUsesCalendarWeekdayConstants() {
        assertEquals(Calendar.SUNDAY, Days.weekday("2026-12-06"))
    }
}
