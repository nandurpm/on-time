package dev.ontime.device

import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LunchReminderTest {
    private val india = ZoneId.of("Asia/Kolkata")
    private val monday = LocalDate.parse("2026-12-07")
    private val sunday = monday.plusDays(6)
    private fun at(date: LocalDate, time: String) = date.atTime(LocalTime.parse(time)).atZone(india).toInstant()

    @Test fun aSavedPunchSchedulesExactly1255InWorkTimezone() {
        val punch = at(monday, "08:10").toEpochMilli()
        assertEquals(at(monday, "12:55"), lunchReminderInstant(monday, india, punch, at(monday, "08:11")))
        assertEquals(at(monday, "12:55"), lunchReminderInstant(monday, india, punch, at(monday, "13:04")))
        assertEquals(LocalTime.of(12, 55), effectiveReminderTime(Reminder.LUNCH, emptyMap(), "11:00"))
    }

    @Test fun unpunchedFuturePastAndAfterLunchPunchesAreNotEligible() {
        val now = at(monday, "12:58")
        assertNull(lunchReminderInstant(monday, india, null, now))
        assertNull(lunchReminderInstant(monday, india, at(monday.minusDays(1), "09:00").toEpochMilli(), now))
        assertNull(lunchReminderInstant(monday, india, at(monday, "13:00").toEpochMilli(), now))
        assertNull(lunchReminderInstant(monday, india, at(monday, "12:56").toEpochMilli(), now))
        assertNull(lunchReminderInstant(monday, india, at(monday, "08:00").toEpochMilli(), at(monday, "13:10")))
        assertNull(lunchReminderInstant(monday, india, at(monday, "08:00").toEpochMilli(), at(monday.plusDays(1), "12:55")))
    }

    @Test fun aSundayOnlyGetsEnglishIfThereWasAPunch() {
        val lunch = at(sunday, "12:55")
        val start = LocalTime.of(8, 15)
        assertNull(lunchReminderInstant(sunday, india, null, lunch))
        assertEquals(lunch, lunchReminderInstant(sunday, india, at(sunday, "08:10").toEpochMilli(), lunch))
        assertTrue(shouldNotify(Reminder.LUNCH, sunday.dayOfWeek, false, false, LUNCH_TIME, start, true, false, false))
        assertFalse(shouldNotify(Reminder.LUNCH, sunday.dayOfWeek, true, false, LUNCH_TIME, start, false, false, false))
        assertEquals("🍱 Time for lunch!", lunchCopy(sunday).title)
        assertFalse((lunchCopy(sunday).title + lunchCopy(sunday).body).any { it in '\u0B80'..'\u0BFF' })
    }

    @Test fun mondayThroughSaturdayRotateTheApprovedTamilCopy() {
        val copy = (0L..5L).map { lunchCopy(monday.plusDays(it)) }
        assertEquals(6, copy.toSet().size)
        assertTrue(copy.all { row -> row.title.any { it in '\u0B80'..'\u0BFF' } })
        assertEquals("🍱 மதிய உணவு நேரம்!", copy.first().title)
    }
}
