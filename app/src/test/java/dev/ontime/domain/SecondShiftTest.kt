package dev.ontime.domain

import java.time.LocalDate
import java.time.LocalTime
import org.junit.Assert.*
import org.junit.Test

class SecondShiftTest {
    private val weekday = LocalDate.parse("2026-12-03")
    private val saturday = LocalDate.parse("2026-12-05")
    private fun at(time: String) = LocalTime.parse(time)

    @Test fun choiceIncludesTheLastPunchInMinute() {
        assertFalse(requiresShiftChoice(at("08:30:59")))
        assertTrue(requiresShiftChoice(at("08:31")))
        assertTrue(requiresShiftChoice(at("12:30:59")))
        assertFalse(requiresShiftChoice(at("12:31")))
        assertEquals(DayStatus.BLOCKED, AttendanceEngine.evaluate(
            weekday, at("12:31"), null, shift = PunchShift.SECOND_SHIFT
        ).status)
    }

    @Test fun scheduledSlotDeterminesFullDayTarget() {
        val cases = mapOf("10:45" to "19:45", "11:30:59" to "19:45", "11:31" to "20:45",
            "11:45" to "20:45", "12:30" to "20:45")
        for ((arrival, target) in cases) {
            val policy = AttendancePolicy(breakMinutes = 30)
            assertEquals(DayStatus.HALF_DAY, AttendanceEngine.evaluate(
                weekday, at(arrival), at(target).minusSeconds(1), policy = policy, shift = PunchShift.SECOND_SHIFT
            ).status)
            assertEquals(DayStatus.FULL_DAY, AttendanceEngine.evaluate(
                weekday, at(arrival), at(target), policy = policy, shift = PunchShift.SECOND_SHIFT
            ).status)
        }
    }

    @Test fun leavingBeforeRegularEndIsAbsentOnWeekdaysAndSaturdays() {
        val policy = AttendancePolicy()
        for (date in listOf(weekday, saturday)) {
            val cutoff = policy.end(date)
            assertEquals(DayStatus.ABSENT, AttendanceEngine.evaluate(
                date, at("11:30"), cutoff.minusSeconds(1), shift = PunchShift.SECOND_SHIFT
            ).status)
            assertEquals(DayStatus.HALF_DAY, AttendanceEngine.evaluate(
                date, at("11:30"), cutoff, shift = PunchShift.SECOND_SHIFT
            ).status)
        }
    }

    @Test fun permissionUsesSlotTargetAndMonthlyAllowance() {
        val cases = mapOf("11:30" to ("18:45" to "17:45"), "11:45" to ("19:45" to "18:45"))
        for ((arrival, departures) in cases) {
            for ((permission, departure) in listOf(Permission.ONE_HOUR to departures.first, Permission.TWO_HOURS to departures.second)) {
                val fullDay = AttendanceEngine.evaluate(
                    weekday, at(arrival), at(departure), shift = PunchShift.SECOND_SHIFT, permission = permission
                )
                assertEquals(DayStatus.FULL_DAY, fullDay.status)
                assertEquals(permission, fullDay.permission)

                val tooEarly = AttendanceEngine.evaluate(
                    weekday, at(arrival), at(departure).minusSeconds(1), shift = PunchShift.SECOND_SHIFT, permission = permission
                )
                assertEquals(DayStatus.HALF_DAY, tooEarly.status)
                assertNull(tooEarly.permission)

                val used = MonthlyUsage(oneHour = true, twoHours = true)
                val exhausted = AttendanceEngine.evaluate(
                    weekday, at(arrival), at(departure), used = used, shift = PunchShift.SECOND_SHIFT, permission = permission
                )
                assertEquals(DayStatus.HALF_DAY, exhausted.status)
                assertNull(exhausted.permission)
            }
        }
    }

    @Test fun halfDayChoiceCannotBeUpgradedWithPermission() {
        val result = AttendanceEngine.evaluate(
            weekday, at("11:30"), at("19:45"), shift = PunchShift.HALF_DAY, permission = Permission.ONE_HOUR
        )
        assertEquals(DayStatus.HALF_DAY, result.status)
        assertNull(result.permission)
    }

    @Test fun priorSecondShiftKeepsTheSavedElapsedTimeRule() {
        val policy = AttendancePolicy(breakMinutes = 30)
        val legacy = AttendanceEngine.evaluate(
            weekday, at("11:40"), at("20:25"), policy = policy,
            shift = PunchShift.SECOND_SHIFT, scheduledSecondShift = false
        )
        assertEquals(DayStatus.FULL_DAY, legacy.status)
        assertEquals(495L, legacy.workedMinutes)
    }

    @Test fun shiftChoiceThresholdIsExposedForUserFacingCopy() {
        assertEquals(LocalTime.of(8, 30), SHIFT_CHOICE_AFTER)
        assertFalse(requiresShiftChoice(SHIFT_CHOICE_AFTER))
        assertTrue(requiresShiftChoice(SHIFT_CHOICE_AFTER.plusMinutes(1)))
    }
}
