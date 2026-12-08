package dev.ontime.device

import dev.ontime.data.Day
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalTime

class ReminderPolicyTest {
    private fun shows(kind: Reminder, day: DayOfWeek = DayOfWeek.MONDAY, off: Boolean = false,
                      holiday: Boolean = false, now: String = "08:05", inside: Boolean = false,
                      outside: Boolean = false, second: Boolean = false, scheduled: String? = null) =
        shouldNotify(kind, day, !off, holiday, LocalTime.parse(now), LocalTime.of(8, 15),
            inside, outside, second, scheduled?.let(LocalTime::parse))

    @Test fun morningOnlyBeforeShiftAndBeforePunch() {
        assertTrue(shows(Reminder.FIRST))
        assertTrue(shows(Reminder.URGENT, now = "08:12"))
        assertFalse(shows(Reminder.URGENT, inside = true))
        assertFalse(shows(Reminder.URGENT, now = "08:15"))
    }

    @Test fun delayedMorningAlarmsHaveBoundedGrace() {
        assertTrue(shows(Reminder.URGENT, now = "08:15", scheduled = "08:12"))
        assertTrue(shows(Reminder.FIRST, now = "09:15", scheduled = "08:05"))
        assertFalse(shows(Reminder.FIRST, now = "09:16", scheduled = "08:05"))
        assertFalse(shows(Reminder.FIRST, now = "08:18", scheduled = "08:15"))
        assertFalse(shows(Reminder.URGENT, now = "08:07", scheduled = "08:12"))
        assertFalse(shows(Reminder.URGENT, now = "08:19", scheduled = "08:12", inside = true))
        assertFalse(shows(Reminder.FIRST, now = "08:19", scheduled = "08:05", holiday = true))
        assertFalse(shows(Reminder.FIRST, now = "08:19", scheduled = "08:05", off = true))
    }

    @Test fun morningRemindersMustPrecedeEveryConfiguredWorkingShift() {
        val config = mapOf("weekdayStart" to "08:15", "saturdayStart" to "07:30")
        assertTrue(morningTimeAllowed(Reminder.FIRST, LocalTime.parse("07:29"), config))
        assertFalse(morningTimeAllowed(Reminder.URGENT, LocalTime.parse("07:30"), config))
        assertTrue(morningTimeAllowed(Reminder.OUT, LocalTime.parse("17:00"), config))
        assertEquals(LocalTime.parse("07:20"), effectiveReminderTime(Reminder.FIRST, config, "08:05"))
        assertEquals(LocalTime.parse("07:27"), effectiveReminderTime(Reminder.URGENT, config, "08:12"))
        assertEquals(LocalTime.parse("08:15"), morningCutoff(config + ("workingDays" to "1,2,3,4,5")))
        assertNull(effectiveReminderTime(Reminder.URGENT, config + ("saturdayStart" to "00:00"), "08:12"))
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
    @Test fun secondShiftReminderUsesPunchTimeAndSavedBreak() {
        val incoming = java.time.Instant.parse("2026-12-03T06:10:00Z")
        org.junit.Assert.assertEquals(java.time.Instant.parse("2026-12-03T14:25:00Z"), secondShiftTarget(incoming, 0))
        org.junit.Assert.assertEquals(java.time.Instant.parse("2026-12-03T14:55:00Z"), secondShiftTarget(incoming, 30))
        org.junit.Assert.assertNull(effectiveReminderTime(Reminder.SECOND, emptyMap(), "16:01"))
    }
    @Test fun scheduledSecondShiftReminderFollowsTheSavedSlot() {
        val record = Day(
            date = "2026-12-03",
            inAt = java.time.Instant.parse("2026-12-03T06:15:00Z").toEpochMilli(),
            zone = "Asia/Kolkata",
            secondShift = true,
            rules = """{"punchShift":"SECOND_SHIFT","scheduledSecondShift":"true","breakMinutes":"30"}""",
        )
        assertEquals(java.time.Instant.parse("2026-12-03T15:15:00Z"), secondShiftReminderInstant(record))
    }
    @Test fun departureReminderUsesTheSavedShiftAndWorkTimezone() {
        val zone = java.time.ZoneId.of("Asia/Kolkata")
        val date = java.time.LocalDate.parse("2026-12-05")
        val punch = date.atTime(8, 15).atZone(zone).toInstant().toEpochMilli()
        val day = Day(date.toString(), inAt = punch, zone = zone.id,
            rules = """{"saturdayEnd":"17:00","datedSchedule":"true","workingDays":"1,2,3,4,5,6"}""")
        assertEquals(date.atTime(17, 0).atZone(zone).toInstant(),
            savedDepartureTarget(Reminder.SAT, day,
                mapOf("saturdayEnd" to "15:30", "timezone" to "America/New_York"), "15:30"))
        assertNull(savedDepartureTarget(Reminder.SAT, day.copy(outAt = punch + 1), emptyMap(), null))
    }
}
