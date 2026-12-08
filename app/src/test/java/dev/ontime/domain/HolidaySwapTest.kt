package dev.ontime.domain

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HolidaySwapTest {
    private val sunday = LocalDate.of(2026, 12, 13)
    private val holiday = LocalDate.of(2026, 12, 16)
    private val regular = mapOf("workingDays" to "1,2,3,4,5,6", "saturdayEnd" to "15:30", "weekdayEnd" to "17:00")
    private fun configuration(extend: Boolean) =
        regular + (HOLIDAY_SWAPS_KEY to encodeHolidaySwaps(listOf(HolidaySwap(sunday, holiday, extend))))

    @Test fun planRoundTripsAndSundayAloneIsRegular() {
        val settings = configuration(false)
        assertEquals(listOf(HolidaySwap(sunday, holiday, false)), settings.holidaySwaps())
        val planned = settings.withDatedSchedule(sunday)
        assertTrue(DayOfWeek.SUNDAY.value in planned.scheduledWorkdays())
        assertEquals("08:15", planned["weekdayStart"])
        assertEquals("15:30", planned["weekdayEnd"])
        assertFalse(7 in settings.withDatedSchedule(sunday.plusWeeks(1)).scheduledWorkdays())
        assertEquals("17:00", settings.withDatedSchedule(sunday.plusDays(1))["weekdayEnd"])
        assertEquals("15:30", settings.withDatedSchedule(sunday.minusDays(1))["saturdayEnd"])
        assertFalse(settings.holidaySwaps().single().isWorkingOverride(holiday))
    }

    @Test fun checkboxExtendsOnlyThePrecedingSaturdayAndMovesItsOvertimeThreshold() {
        val settings = configuration(true)
        val planned = settings.withDatedSchedule(sunday.minusDays(1))
        assertEquals("17:00", planned["saturdayEnd"])
        assertEquals("17:00", planned["saturdayOtStart"])
        assertEquals("15:30", settings.withDatedSchedule(sunday.plusDays(6))["saturdayEnd"])
    }

    @Test fun duplicateDatesAndBadPayloadsAreRejectedWithoutChangingTheWeeklySchedule() {
        val first = HolidaySwap(sunday, holiday, false)
        assertTrue(runCatching { encodeHolidaySwaps(listOf(first, HolidaySwap(sunday.plusWeeks(1), holiday, true))) }.isFailure)
        assertTrue(runCatching { HolidaySwap(sunday.minusDays(1), holiday, false) }.isFailure)
        assertTrue(runCatching { HolidaySwap(sunday, sunday.minusDays(1), false) }.isFailure)
        assertEquals(emptyList<HolidaySwap>(), mapOf(HOLIDAY_SWAPS_KEY to "invalid").holidaySwaps())
        assertEquals(regular, regular.withDatedSchedule(sunday))
    }
    @Test fun reconcilesIndependentCalendarChangesAndRejectsAnOverlap() {
        val sunday = LocalDate.parse("2026-12-06")
        val first = HolidaySwap(sunday, sunday.plusDays(1), false)
        val second = HolidaySwap(sunday.plusWeeks(1), sunday.plusDays(8), true)
        val local = encodeHolidaySwaps(listOf(first))
        assertEquals(listOf(first, second),
            decodeHolidaySwaps(mergeHolidaySwaps("", local, encodeHolidaySwaps(listOf(second)))))
        val overlapping = second.copy(holiday = first.holiday)
        assertTrue(runCatching {
            mergeHolidaySwaps("", local, encodeHolidaySwaps(listOf(overlapping)))
        }.isFailure)
    }
}
