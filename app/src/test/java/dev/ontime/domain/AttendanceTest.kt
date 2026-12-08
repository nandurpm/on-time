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

    @Test fun sundayAndHolidayOvertimeCountOnlyFinishedHours() {
        val start = LocalTime.of(9, 0)
        for ((date, holiday) in listOf(saturday.plusDays(1) to false, friday to true)) {
            for ((minutes, overtime) in listOf(40L to 0L, 50L to 0L, 60L to 60L, 110L to 60L, 120L to 120L)) {
                val end = start.plusMinutes(minutes)
                val result = AttendanceEngine.evaluate(date, start, end, holiday = holiday, extra = ExtraWork.OT)
                assertEquals(minutes, result.workedMinutes)
                assertEquals(overtime, result.overtimeMinutes)
                assertEquals(0L, AttendanceEngine.evaluate(date, start, end,
                    holiday = holiday, extra = ExtraWork.C_OFF).overtimeMinutes)
            }
        }
    }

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

    @Test fun inclusiveArrivalBandsAcrossAllFourAllowanceStates() {
        val states = listOf(MonthlyUsage(), MonthlyUsage(first = 3), MonthlyUsage(second = 3), MonthlyUsage(3, 3))
        val neither = listOf(null, null, null, null)
        val firstBand = listOf(Allowance.FIRST, Allowance.SECOND, Allowance.FIRST, null)
        val secondBand = listOf(Allowance.SECOND, Allowance.SECOND, null, null)
        val cases = mapOf(
            "08:14" to neither, "08:15" to neither,
            "08:16" to firstBand, "08:19" to firstBand, "08:20:59" to firstBand,
            "08:21" to secondBand, "08:29" to secondBand, "08:30:59" to secondBand,
        )
        for ((date, end) in listOf(friday to "17:00", saturday to "15:30")) {
            for ((time, expected) in cases) {
                val onTime = LocalTime.parse(time) < LocalTime.of(8, 16)
                states.forEachIndexed { index, usage ->
                    val result = day(time, end, usage, date)
                    val status = if (onTime || expected[index] != null) DayStatus.FULL_DAY else DayStatus.HALF_DAY
                    val case = "$date $time $usage"
                    assertEquals(case, status, result.status)
                    assertEquals(case, expected[index], result.allowance)
                }
            }
        }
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

    @Test fun secondShiftRequiresStrictlyAfterFourAndCoveredDeparture() {
        assertEquals(DayStatus.HALF_DAY, day("11:30", "16:00").status)
        assertEquals(DayStatus.HALF_DAY, day("11:30", "16:00:01").status)
        assertEquals(DayStatus.FULL_DAY, day("11:30", "17:00").status)
        assertEquals(DayStatus.HALF_DAY, day("11:30", "16:00", date = saturday).status)
        assertEquals(DayStatus.FULL_DAY, day("11:30", "16:00:01", date = saturday).status)
        assertEquals(DayStatus.HALF_DAY, day("11:29", "17:00").status)
        assertEquals(DayStatus.HALF_DAY, day("11:31", "17:00").status)
        val start = LocalTime.of(11, 30)
        assertEquals(DayStatus.HALF_DAY, AttendanceEngine.evaluate(friday, start, LocalTime.of(16, 0),
            permission = Permission.ONE_HOUR).status)
        assertEquals(DayStatus.FULL_DAY, AttendanceEngine.evaluate(friday, start, LocalTime.of(16, 1),
            permission = Permission.ONE_HOUR).status)
    }

    @Test fun fullAttendanceStartsAtTheConfiguredEnd() {
        val thursday = friday.minusDays(1)
        assertEquals(DayStatus.HALF_DAY, day("08:02", "16:23", date = thursday).status)
        assertEquals(DayStatus.FULL_DAY, AttendanceEngine.evaluate(thursday, LocalTime.of(8, 2),
            LocalTime.of(16, 23), permission = Permission.ONE_HOUR).status)
        assertEquals(DayStatus.HALF_DAY, day("08:15", "16:59:59").status)
        assertEquals(DayStatus.FULL_DAY, day("08:15", "17:00").status)
        assertEquals(DayStatus.HALF_DAY, day("08:15", "15:29:59", date = saturday).status)
        assertEquals(DayStatus.FULL_DAY, day("08:15", "15:30", date = saturday).status)

        val custom = AttendancePolicy(weekdayEnd = LocalTime.of(16, 30), saturdayEnd = LocalTime.of(15, 0))
        for ((date, end) in listOf(friday to custom.weekdayEnd, saturday to custom.saturdayEnd)) {
            assertEquals(DayStatus.HALF_DAY, AttendanceEngine.evaluate(date, LocalTime.of(8, 15),
                end.minusSeconds(1), policy = custom).status)
            assertEquals(DayStatus.FULL_DAY, AttendanceEngine.evaluate(date, LocalTime.of(8, 15),
                end, policy = custom).status)
        }
    }

    @Test fun historicalPoliciesKeepOriginalDepartureCutoffs() {
        val legacy = AttendancePolicy(requireShiftEnd = false)
        val start = LocalTime.of(8, 15)
        assertEquals(DayStatus.FULL_DAY, AttendanceEngine.evaluate(friday, start, LocalTime.of(14, 0), policy = legacy).status)
        assertEquals(DayStatus.FULL_DAY, AttendanceEngine.evaluate(saturday, start, LocalTime.of(12, 45), policy = legacy).status)
        assertEquals(DayStatus.FULL_DAY, AttendanceEngine.evaluate(friday, LocalTime.of(11, 30),
            LocalTime.of(16, 0, 1), policy = legacy).status)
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
        assertEquals(60L, day("08:15", "18:30").overtimeMinutes)
        assertEquals(120L, day("08:15", "19:00").overtimeMinutes)
        assertEquals(0L, day("08:15", "16:29", date = saturday).overtimeMinutes)
        assertEquals(60L, day("08:15", "17:20", date = saturday).overtimeMinutes)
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

    @Test fun afternoonExtraWorkDoesNotUseTheNormalPunchInCutoff() {
        val start = LocalTime.of(14, 0)
        val end = LocalTime.of(17, 0)
        assertEquals(DayStatus.BLOCKED, AttendanceEngine.evaluate(friday, start, end).status)
        for ((date, holiday) in listOf(friday to true, saturday.plusDays(1) to false)) {
            assertEquals(DayStatus.OPEN, AttendanceEngine.evaluate(date, start, null, holiday = holiday).status)
            val result = AttendanceEngine.evaluate(date, start, end, holiday = holiday, extra = ExtraWork.OT)
            assertEquals(DayStatus.EXTRA_WORK, result.status)
            assertEquals(180L, result.overtimeMinutes)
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
    @Test fun actualOvertimeAccountsForTheSpringClockChange() {
        val start = java.time.ZonedDateTime.parse("2027-03-13T16:00:00-05:00[America/New_York]")
        val end = java.time.ZonedDateTime.parse("2027-03-14T04:00:00-04:00[America/New_York]")
        val overtime = AttendanceEngine.elapsedRegularOvertime(start, end, LocalTime.of(17, 0))
        assertEquals(600L, overtime)
    }
}
