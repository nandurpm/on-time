package dev.ontime.domain

import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import org.junit.Assert.*
import org.junit.Test

class WorkCalendarPreviewTest {
    private val month = YearMonth.of(2026, 12)
    private val sunday = LocalDate.of(2026, 12, 6)
    private val replacement = LocalDate.of(2026, 12, 8)
    private val swap = HolidaySwap(sunday, replacement, true)

    private fun settings(swap: HolidaySwap) = mapOf(HOLIDAY_SWAPS_KEY to encodeHolidaySwaps(listOf(swap)))

    @Test fun monthHasAllDatesAndDefaultShifts() {
        val days = previewWorkMonth(month, emptyMap(), emptyMap())
        assertEquals(31, days.size)
        assertEquals(month.atEndOfMonth(), days.last().date)
        assertEquals(PlannedWorkDayKind.REGULAR_SHIFT, days[0].kind)
        assertEquals(LocalTime.of(8, 15), days[0].start)
        assertEquals(LocalTime.of(17, 0), days[0].end)
        assertEquals(LocalTime.of(15, 30), days[4].end)
        assertEquals(PlannedWorkDayKind.WEEKLY_OFF, days[5].kind)
    }

    @Test fun scheduleReadsCustomWorkdaysAndTimes() {
        val values = mapOf("workingDays" to "5, 7", "weekdayStart" to "09:30", "weekdayEnd" to "18:45")
        val days = previewWorkMonth(month, values, emptyMap())
        assertEquals(PlannedWorkDayKind.WEEKLY_OFF, days[4].kind)
        assertEquals(PlannedWorkDayKind.REGULAR_SHIFT, days[5].kind)
        assertEquals(LocalTime.of(9, 30), days[5].start)
        assertEquals(LocalTime.of(18, 45), days[5].end)
    }

    @Test fun datedWorkingOverridesWinOverEnabledHolidayRows() {
        val days = previewWorkMonth(month, settings(swap),
            mapOf(sunday.toString() to "Public holiday", swap.saturday.toString() to "Company holiday"))
        assertEquals(PlannedWorkDayKind.WORKING_SUNDAY, days[5].kind)
        assertEquals(LocalTime.of(8, 15), days[5].start)
        assertEquals(LocalTime.of(15, 30), days[5].end)
        assertEquals(replacement, days[5].partnerDate)
        assertEquals(PlannedWorkDayKind.EXTENDED_SATURDAY, days[4].kind)
        assertEquals(LocalTime.of(17, 0), days[4].end)
        assertEquals(sunday, days[4].partnerDate)
        assertEquals(PlannedWorkDayKind.SWAPPED_HOLIDAY, days[7].kind)
        assertEquals(sunday, days[7].partnerDate)
    }

    @Test fun companyHolidayWithoutOverrideHasNoShift() {
        val day = previewWorkMonth(month, emptyMap(), mapOf("2026-12-01" to "Site closure")).first()
        assertEquals(PlannedWorkDayKind.COMPANY_HOLIDAY, day.kind)
        assertEquals("Site closure", day.holidayName)
        assertNull(day.start)
        assertTrue(day.isHoliday)
        assertFalse(day.isScheduledShift)
    }

    @Test fun replacementHolidayStillShowsAnExistingHolidayTitle() {
        val day = previewWorkMonth(month, settings(swap), mapOf(replacement.toString() to "Festival"))[7]
        assertEquals(PlannedWorkDayKind.SWAPPED_HOLIDAY, day.kind)
        assertEquals("Festival", day.holidayName)
        assertNull(day.start)
    }

    @Test fun noSaturdayExtensionKeepsOrdinarySaturdayHours() {
        val day = previewWorkMonth(month, settings(swap.copy(extendSaturday = false)), emptyMap())[4]
        assertEquals(PlannedWorkDayKind.REGULAR_SHIFT, day.kind)
        assertEquals(LocalTime.of(15, 30), day.end)
    }

    @Test fun malformedClockValueDoesNotClaimADefaultShiftTime() {
        val day = previewWorkMonth(month, mapOf("weekdayStart" to ""), emptyMap()).first()
        assertTrue(day.isScheduledShift)
        assertNull(day.start)
        assertEquals(LocalTime.of(17, 0), day.end)
    }
}
