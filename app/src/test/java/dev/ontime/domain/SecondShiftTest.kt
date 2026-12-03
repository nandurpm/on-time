package dev.ontime.domain

import java.time.LocalDate
import java.time.LocalTime
import org.junit.Assert.*
import org.junit.Test

class SecondShiftTest {
    private val weekday = LocalDate.parse("2026-12-03")
    private val saturday = LocalDate.parse("2026-12-05")
    private fun at(time:String) = LocalTime.parse(time)
    @Test fun choiceWindowIsStrict() {
        assertFalse(requiresShiftChoice(at("10:30")))
        assertTrue(requiresShiftChoice(at("10:30:01")))
        assertTrue(requiresShiftChoice(at("11:30")))
        assertTrue(requiresShiftChoice(at("12:29:59")))
        assertFalse(requiresShiftChoice(at("12:30")))
    }

    @Test fun countsExactlyEightHoursFifteenAndNeverRegularEnd() {
        for (date in listOf(weekday,saturday)) {
            val arrival = at("11:40")
            val regularEnd = AttendancePolicy().end(date)
            assertEquals(DayStatus.HALF_DAY,AttendanceEngine.evaluate(date,arrival,regularEnd,shift=PunchShift.SECOND_SHIFT).status)
            assertEquals(DayStatus.HALF_DAY,AttendanceEngine.evaluate(date,arrival,at("19:54:59"),shift=PunchShift.SECOND_SHIFT).status)
            assertEquals(DayStatus.FULL_DAY,AttendanceEngine.evaluate(date,arrival,at("19:55"),shift=PunchShift.SECOND_SHIFT).status)
        }
    }

    @Test fun unpaidBreakExtendsTargetAndHalfDayChoiceDoesNotBecomeFullDay() {
        val arrival = at("11:40")
        val policy = AttendancePolicy(breakMinutes=30)
        assertEquals(DayStatus.HALF_DAY,AttendanceEngine.evaluate(weekday,arrival,at("19:55"),policy=policy,shift=PunchShift.SECOND_SHIFT).status)
        val full = AttendanceEngine.evaluate(weekday,arrival,at("20:25"),policy=policy,shift=PunchShift.SECOND_SHIFT)
        assertEquals(DayStatus.FULL_DAY,full.status)
        assertEquals(495L,full.workedMinutes)
        assertFalse(full.late)
        assertEquals(0L,full.overtimeMinutes)
        assertEquals(DayStatus.HALF_DAY,AttendanceEngine.evaluate(weekday,arrival,at("20:25"),policy=policy,shift=PunchShift.HALF_DAY).status)
    }
}
