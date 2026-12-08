package dev.ontime.ui

import dev.ontime.data.Day
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Test

class AttendanceBreakdownTest {
    private val today = LocalDate.parse("2026-12-08")

    @Test
    fun countsFinalizedFullAndHalfDaysSeparatelyFromExtraWorkAndOvertime() {
        val rows = listOf(
            Day("2026-12-01", inAt = 1, outAt = 2, status = "FULL_DAY", late = true, otMinutes = 60),
            Day("2026-12-02", inAt = 1, outAt = 2, status = "HALF_DAY", late = true),
            Day("2026-12-03", inAt = 1, outAt = 2, status = "EXTRA_WORK", otMinutes = 90),
            Day("2026-12-04", status = "ABSENT", late = true, otMinutes = 120),
        )

        val result = attendanceBreakdown(rows, today)

        assertEquals(AttendanceBreakdown(1, 1, 2, 0, 0, 1, 150L), result)
        assertEquals(3, result.workedHalfDays)
    }

    @Test
    fun unfinishedPunchesAreNotCreditedAndPastMissingOutIsNotOpenToday() {
        val rows = listOf(
            Day("2026-12-07", inAt = 1, status = "FULL_DAY", late = true, otMinutes = 180),
            Day("2026-12-08", inAt = 1, status = "OPEN", late = true),
            Day("2026-12-06", outAt = 2, status = "HALF_DAY"),
        )

        assertEquals(
            AttendanceBreakdown(0, 0, 2, 1, 1, 0, 0L),
            attendanceBreakdown(rows, today),
        )
    }

    @Test
    fun excludesFutureAndUnreadableRecordDates() {
        val rows = listOf(
            Day("2026-12-09", inAt = 1, outAt = 2, status = "FULL_DAY", late = true, otMinutes = 60),
            Day("2026-12-10", inAt = 1),
            Day("not-a-date", inAt = 1, outAt = 2, status = "HALF_DAY"),
        )

        assertEquals(
            AttendanceBreakdown(0, 0, 0, 0, 0, 0, 0L),
            attendanceBreakdown(rows, today),
        )
    }

    @Test
    fun keepsOvertimeAsALongEvenForLargeStoredDurations() {
        val rows = listOf(
            Day("2026-12-01", inAt = 1, outAt = 2, otMinutes = Int.MAX_VALUE),
            Day("2026-12-02", inAt = 1, outAt = 2, otMinutes = Int.MAX_VALUE),
        )

        assertEquals(2L * Int.MAX_VALUE, attendanceBreakdown(rows, today).recordedOvertimeMinutes)
    }
}
