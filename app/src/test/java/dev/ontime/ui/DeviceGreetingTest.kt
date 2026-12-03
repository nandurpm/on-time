package dev.ontime.ui

import java.time.Instant
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Test

class DeviceGreetingTest {
    private val utc = ZoneId.of("UTC")

    @Test fun handlesEachBoundary() {
        val cases = mapOf(
            "00:00" to "Good night", "04:59" to "Good night", "05:00" to "Good morning",
            "11:59" to "Good morning", "12:00" to "Good afternoon", "16:59" to "Good afternoon",
            "17:00" to "Good evening", "20:59" to "Good evening", "21:00" to "Good night",
        )
        cases.forEach { (time, expected) ->
            assertEquals(expected, deviceGreeting(Instant.parse("2026-12-03T${time}:00Z"), utc))
        }
    }

    @Test fun usesDeviceTimezoneForTheSameInstant() {
        val instant = Instant.parse("2026-12-03T11:30:00Z")
        assertEquals("Good morning", deviceGreeting(instant, utc))
        assertEquals("Good evening", deviceGreeting(instant, ZoneId.of("Asia/Kolkata")))
    }
}
