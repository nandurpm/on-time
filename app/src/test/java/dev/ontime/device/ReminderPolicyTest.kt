package dev.ontime.device

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalTime

class ReminderPolicyTest {
    private fun shows(kind: Reminder, day: DayOfWeek = DayOfWeek.MONDAY, off: Boolean = false,
                      holiday: Boolean = false, now: String = "08:05", inside: Boolean = false,
                      outside: Boolean = false, second: Boolean = false) =
        shouldNotify(kind, day, !off, holiday, LocalTime.parse(now), LocalTime.of(8, 15), inside, outside, second)

    @Test fun morningOnlyBeforeShiftAndBeforePunch() {
        assertTrue(shows(Reminder.FIRST))
        assertTrue(shows(Reminder.URGENT, now = "08:12"))
        assertFalse(shows(Reminder.URGENT, inside = true))
        assertFalse(shows(Reminder.URGENT, now = "08:15"))
    }

    @Test fun holidaysAndWeekendsOverrideNormalAlarms() {
        assertFalse(shows(Reminder.FIRST, day = DayOfWeek.SUNDAY, off = true))
        assertFalse(shows(Reminder.SAT, day = DayOfWeek.SATURDAY, holiday = true, inside = true))
        assertTrue(shows(Reminder.HOLIDAY, day = DayOfWeek.SUNDAY, off = true, holiday = true))
        assertFalse(shows(Reminder.HOLIDAY))
    }

    @Test fun departureUsesMatchingShiftOnlyWhileClockedIn() {
        assertFalse(shows(Reminder.OUT))
        assertTrue(shows(Reminder.OUT, inside = true))
        assertFalse(shows(Reminder.OUT, inside = true, outside = true))
        assertFalse(shows(Reminder.OUT, day = DayOfWeek.SATURDAY, inside = true))
        assertTrue(shows(Reminder.SAT, day = DayOfWeek.SATURDAY, inside = true))
        assertFalse(shows(Reminder.SAT, day = DayOfWeek.SATURDAY, inside = true, second = true))
        assertTrue(shows(Reminder.SECOND, day = DayOfWeek.SATURDAY, inside = true, second = true))
    }
}
