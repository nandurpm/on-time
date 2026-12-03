package dev.ontime.domain

import java.time.LocalDate
import java.time.LocalTime
import org.junit.Assert.*
import org.junit.Test

class AttendanceTest {
    private val friday = LocalDate.of(2026, 12, 4)
    private val saturday = friday.plusDays(1)
    private fun day(start: String, end: String? = "17:00", used: MonthlyUsage = MonthlyUsage(), date: LocalDate = friday) =
        AttendanceEngine.evaluate(date, LocalTime.parse(start), end?.let { LocalTime.parse(it) }, used)

    @Test fun arrivalBoundaries() {
        listOf(
            "08:15" to DayStatus.FULL_DAY, "08:16" to DayStatus.FULL_DAY,
            "08:20" to DayStatus.FULL_DAY, "08:21" to DayStatus.FULL_DAY,
            "08:30" to DayStatus.FULL_DAY, "08:31" to DayStatus.HALF_DAY,
            "11:29" to DayStatus.HALF_DAY, "11:30" to DayStatus.FULL_DAY,
            "11:31" to DayStatus.HALF_DAY, "12:30" to DayStatus.HALF_DAY,
            "12:31" to DayStatus.BLOCKED
        ).forEach { (time, status) -> assertEquals(time, status, day(time).status) }
        assertFalse(day("08:15:59").late)
        assertTrue(day("08:16").late)
        assertEquals(Allowance.FIRST, day("08:20").allowance)
        assertEquals(Allowance.SECOND, day("08:21").allowance)
    }

    @Test fun categoryExhaustionAndReset() {
        var used = MonthlyUsage()
        repeat(6) { index ->
            val result = day("08:16", used = used)
            assertEquals(if (index < 3) Allowance.FIRST else Allowance.SECOND, result.allowance)
            used = used.withDay(result)
        }
        assertEquals(DayStatus.HALF_DAY, day("08:16", used = used).status)
        assertEquals(DayStatus.HALF_DAY, day("08:21", used = MonthlyUsage(second = 3)).status)
        val history = mapOf(friday to day("08:16"))
        assertEquals(1, AttendanceEngine.usageBefore(saturday, history).first)
        assertEquals(0, AttendanceEngine.usageBefore(friday.plusMonths(1), history).first)
    }

    @Test fun secondShiftRequiresStrictlyAfterFour() {
        for (date in listOf(friday, saturday)) {
            assertEquals(0.5, day("11:30", "16:00", date = date).units, 0.0)
            assertEquals(1.0, day("11:30", "16:00:01", date = date).units, 0.0)
            assertEquals(0.5, day("11:29", "16:01", date = date).units, 0.0)
            assertEquals(0.5, day("11:31", "16:01", date = date).units, 0.0)
        }
    }

    @Test fun earlyDepartureBoundaries() {
        assertEquals(0.5, day("08:15", "13:59").units, 0.0)
        assertEquals(1.0, day("08:15", "14:00").units, 0.0)
        assertEquals(0.5, day("08:15", "12:44", date = saturday).units, 0.0)
        assertEquals(1.0, day("08:15", "12:45", date = saturday).units, 0.0)
    }

    @Test fun permissionIsExplicitAndCannotClearLatePenalty() {
        val start = LocalTime.of(9, 0)
        val end = LocalTime.of(16, 0)
        val applied = AttendanceEngine.evaluate(friday, start, end, permission = Permission.ONE_HOUR)
        assertEquals(0.5, applied.units, 0.0)
        assertEquals(Permission.ONE_HOUR, applied.permission)
        val used = MonthlyUsage().withDay(applied)
        assertEquals(listOf(Permission.TWO_HOURS), AttendanceEngine.eligiblePermissions(friday, end, used, AttendancePolicy()))
        assertTrue(runCatching {
            AttendanceEngine.evaluate(friday, start, end, used, permission = Permission.ONE_HOUR)
        }.isFailure)
        assertNull(day("08:15", "16:00").permission)
        assertTrue(AttendanceEngine.eligiblePermissions(friday, LocalTime.NOON, used, AttendancePolicy()).isEmpty())
    }

    @Test fun overtimeMinimumAndMissingPunch() {
        assertEquals(0L, day("08:15", "17:59").overtimeMinutes)
        assertEquals(60L, day("08:15", "18:00").overtimeMinutes)
        assertEquals(90L, day("08:15", "18:30").overtimeMinutes)
        assertEquals(60L, day("08:15", "16:30", date = saturday).overtimeMinutes)
        assertEquals(DayStatus.OPEN, day("08:15", null).status)
        assertTrue(runCatching { day("08:15", "08:00") }.isFailure)
    }

    @Test fun sundayAndHolidayClassification() {
        for ((date, holiday) in listOf(friday to true, saturday.plusDays(1) to false)) {
            val start = LocalTime.of(9, 0)
            val end = LocalTime.of(12, 0)
            val result = AttendanceEngine.evaluate(date, start, end, holiday = holiday, extra = ExtraWork.OT)
            assertEquals(DayStatus.EXTRA_WORK, result.status)
            assertEquals(180L, result.workedMinutes)
            assertEquals(180L, result.overtimeMinutes)
            assertNull(result.allowance)
            val comp = AttendanceEngine.evaluate(date, start, end, holiday = holiday, extra = ExtraWork.C_OFF)
            assertEquals(ExtraWork.C_OFF, comp.extra)
            assertEquals(0L, comp.overtimeMinutes)
        }
    }

    @Test fun leaveAndExpiry() {
        val leave = listOf(LeaveEntry(friday, LeaveKind.CL, 0.5))
        assertEquals(14.5, LeaveLedger.casualRemaining(saturday, leave), 0.0)
        assertEquals(15.0, LeaveLedger.casualRemaining(friday.plusYears(1), leave), 0.0)
        val credits = listOf(CompCredit(friday, 1.0, saturday), CompCredit(friday, 1.0))
        val comp = listOf(LeaveEntry(saturday, LeaveKind.C_OFF, 0.5))
        assertEquals(1.5, LeaveLedger.compRemaining(saturday, credits, comp), 0.0)
        assertEquals(1.0, LeaveLedger.compRemaining(saturday.plusDays(1), credits, comp), 0.0)
        assertTrue(runCatching { LeaveLedger.compRemaining(saturday, emptyList(), comp) }.isFailure)
    }

    @Test fun correctionLimitsUseActionMonth() {
        val fourActions = List(4) { friday }
        val fiveActions = fourActions + friday
        assertTrue(runCatching { CorrectionPolicy.validate(friday, " ", emptyList()) }.isFailure)
        CorrectionPolicy.validate(saturday, "Missing OUT", fourActions)
        assertTrue(runCatching { CorrectionPolicy.validate(saturday, "Missing OUT", fiveActions) }.isFailure)
        CorrectionPolicy.validate(friday.plusMonths(1), "Missing OUT", fiveActions)
    }
}
