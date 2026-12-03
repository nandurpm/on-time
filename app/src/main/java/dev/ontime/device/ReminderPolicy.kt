package dev.ontime.device

import java.time.DayOfWeek
import java.time.LocalTime

internal enum class Reminder(val label: String, val defaultTime: String, val defaultEnabled: Boolean = true) {
    FIRST("Morning reminder", "08:05"), URGENT("Urgent morning reminder", "08:12"),
    OUT("Weekday punch out", "17:00"), SAT("Saturday punch out", "15:30"),
    SECOND("Second-shift punch out", "16:01", false), HOLIDAY("Holiday greeting", "08:05")
}


internal fun shouldNotify(
    kind: Reminder, weekday: DayOfWeek, workingDay: Boolean, holiday: Boolean,
    now: LocalTime, starts: LocalTime, punchedIn: Boolean, punchedOut: Boolean, secondShift: Boolean
): Boolean {
    if (kind == Reminder.HOLIDAY) return holiday
    if (holiday || !workingDay) return false
    return when (kind) {
        Reminder.FIRST, Reminder.URGENT -> !punchedIn && now < starts
        Reminder.OUT -> punchedIn && !punchedOut && !secondShift && weekday != DayOfWeek.SATURDAY
        Reminder.SAT -> punchedIn && !punchedOut && !secondShift && weekday == DayOfWeek.SATURDAY
        Reminder.SECOND -> punchedIn && !punchedOut && secondShift
        Reminder.HOLIDAY -> false
    }
}
