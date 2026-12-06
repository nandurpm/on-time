package dev.ontime.ui

import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.*
import org.junit.Test

class CorrectionMinuteTest {
    private val ist = ZoneId.of("Asia/Kolkata")
    private val saved = Instant.parse("2026-12-05T02:43:45.123Z").toEpochMilli()

    @Test fun awayAndBackReturnsOriginalInstant() {
        val away = correctionMinute(saved, LocalDateTime.parse("2026-12-05T08:14"), ist)
        assertEquals(Instant.parse("2026-12-05T02:44:00Z").toEpochMilli(), away)
        assertEquals(saved, correctionMinute(saved, LocalDateTime.parse("2026-12-05T08:13"), ist))
    }

    @Test fun overnightDateRemainsAnIntentionalChange() {
        val next = correctionMinute(saved, LocalDateTime.parse("2026-12-06T08:13"), ist)
        assertEquals(Instant.parse("2026-12-06T02:43:00Z").toEpochMilli(), next)
    }

    @Test fun ambiguousSavedMinuteKeepsLateOffsetAndSeconds() {
        val zone = ZoneId.of("America/New_York")
        val laterOffset = Instant.parse("2026-11-01T06:30:45Z").toEpochMilli()
        val minute = LocalDateTime.parse("2026-11-01T01:30")
        assertEquals(laterOffset, correctionMinute(laterOffset, minute, zone))
        assertEquals(Instant.parse("2026-11-01T05:30:00Z").toEpochMilli(), correctionMinute(null, minute, zone))
    }

    @Test fun skippedMinuteIsRejected() {
        assertNull(correctionMinute(null, LocalDateTime.parse("2026-03-08T02:30"), ZoneId.of("America/New_York")))
    }
}
