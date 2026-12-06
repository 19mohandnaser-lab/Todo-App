package com.todoapp.app

import org.junit.Assert.assertEquals
import org.junit.Test

class TimeFormatTest {

    @Test
    fun formatsHoursMinutesAndSeconds() {
        assertEquals("1:01:01", TimeFormat.clock(3_661_000L))
    }

    @Test
    fun formatsDurationsUnderOneMinute() {
        assertEquals("0:00:59", TimeFormat.clock(59_999L))
    }

    @Test
    fun clampsNegativeDurationsToZero() {
        assertEquals("0:00:00", TimeFormat.clock(-1_000L))
    }
}
