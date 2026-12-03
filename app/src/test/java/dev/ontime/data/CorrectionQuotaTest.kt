package dev.ontime.data

import java.time.Instant
import java.time.YearMonth
import org.junit.Assert.assertEquals
import org.junit.Test

class CorrectionQuotaTest {
    @Test fun followsIndiaMidnightEvenWhenUtcMonthHasNotChanged() {
        val before = Instant.parse("2026-12-31T18:29:59.999Z").toEpochMilli()
        val atBoundary = Instant.parse("2026-12-31T18:30:00Z").toEpochMilli()
        assertEquals(YearMonth.of(2026, 12), CorrectionQuota.monthAt(before))
        assertEquals(YearMonth.of(2027, 1), CorrectionQuota.monthAt(atBoundary))
        assertEquals(atBoundary, CorrectionQuota.startOf(YearMonth.of(2027, 1)))
    }

    @Test fun correctionAllowanceNeverDisplaysNegative() {
        assertEquals(5, CorrectionQuota.remaining(0))
        assertEquals(1, CorrectionQuota.remaining(4))
        assertEquals(0, CorrectionQuota.remaining(5))
        assertEquals(0, CorrectionQuota.remaining(6))
    }
}
