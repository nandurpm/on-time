package dev.ontime.ui

import dev.ontime.data.Day
import org.junit.Assert.assertEquals
import org.junit.Test

class HomeAttendanceTotalsTest {
    @Test fun countsFinalizedFullAndHalfDaysAndRecordedOvertime() {
        val days = listOf(
            Day("2026-12-01", inAt = 1, outAt = 2, status = "FULL_DAY", otMinutes = 60),
            Day("2026-12-02", inAt = 1, outAt = 2, status = "HALF_DAY"),
            Day("2026-12-03", inAt = 1, outAt = 2, status = "EXTRA_WORK", otMinutes = 90),
            Day("2026-12-04", inAt = 1, status = "OPEN"),
        )
        val totals = homeAttendanceTotals(days, 3, 3)
        assertEquals(1.5, totals.daysWorked, 0.0)
        assertEquals(150, totals.overtimeMinutes)
    }

    @Test fun keepsAllowanceWindowsSeparateAndIncludesOpenPunchUsage() {
        val days = listOf(
            Day("2026-12-01", inAt = 1, outAt = 2, status = "FULL_DAY", allowance = 1),
            Day("2026-12-02", inAt = 1, allowance = 1),
            Day("2026-12-03", inAt = 1, allowance = 2),
        )
        val totals = homeAttendanceTotals(days, 1, 4)
        assertEquals(0, totals.firstAllowanceLeft)
        assertEquals(3, totals.secondAllowanceLeft)
    }
}
