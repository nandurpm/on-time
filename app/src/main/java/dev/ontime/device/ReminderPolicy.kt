package dev.ontime.device

import java.time.DayOfWeek
import java.time.Duration
import java.time.LocalTime

internal enum class Reminder(val label: String, val defaultTime: String, val defaultEnabled: Boolean = true) {
    FIRST("Morning reminder", "08:05"), URGENT("Urgent morning reminder", "08:12"),
    OUT("Weekday punch out", "17:00"), SAT("Saturday punch out", "15:30"),
    SECOND("Second-shift punch out", "16:01", false), HOLIDAY("Holiday greeting", "08:05")
}


internal val Reminder.isMorning: Boolean
    get() = this == Reminder.FIRST || this == Reminder.URGENT

internal const val MORNING_GRACE_MINUTES = 60L

internal fun shiftStart(settings: Map<String, String>, day: DayOfWeek): LocalTime =
    settings[if (day == DayOfWeek.SATURDAY) "saturdayStart" else "weekdayStart"]
        ?.let { runCatching { LocalTime.parse(it) }.getOrNull() } ?: LocalTime.of(8, 15)

internal fun workingDays(settings: Map<String, String>): Set<Int> =
    (settings["workingDays"] ?: "1,2,3,4,5,6").split(",")
        .mapNotNull { it.trim().toIntOrNull()?.takeIf { day -> day in 1..7 } }.toSet()

internal fun morningCutoff(settings: Map<String, String>): LocalTime =
    DayOfWeek.values().filter { it.value in workingDays(settings) }
        .minOfOrNull { shiftStart(settings, it) } ?: shiftStart(settings, DayOfWeek.MONDAY)

internal fun morningTimeAllowed(kind: Reminder, time: LocalTime, settings: Map<String, String>): Boolean =
    !kind.isMorning || time < morningCutoff(settings)

internal fun effectiveReminderTime(kind: Reminder, settings: Map<String, String>, saved: String?): LocalTime? {
    val configured = saved?.let { runCatching { LocalTime.parse(it) }.getOrNull() }
        ?: (when (kind) {
            Reminder.OUT -> settings["weekdayEnd"]
            Reminder.SAT -> settings["saturdayEnd"]
            else -> null
        })?.let { runCatching { LocalTime.parse(it) }.getOrNull() }
        ?: LocalTime.parse(kind.defaultTime)
    if (morningTimeAllowed(kind, configured, settings)) return configured
    val starts = morningCutoff(settings)
    if (starts == LocalTime.MIDNIGHT) return null
    val offset = if (kind == Reminder.FIRST) 10L else 3L
    val startMinute = starts.toSecondOfDay() / 60L
    val fallback = LocalTime.MIDNIGHT.plusMinutes((startMinute - offset).coerceAtLeast(0L))
    return fallback.takeIf { it < starts }
}

internal fun lateMorningReminder(now: LocalTime, starts: LocalTime): Boolean =
    now >= starts && Duration.between(starts, now) <= Duration.ofMinutes(MORNING_GRACE_MINUTES)

internal fun shouldNotify(
    kind: Reminder, weekday: DayOfWeek, workingDay: Boolean, holiday: Boolean,
    now: LocalTime, starts: LocalTime, punchedIn: Boolean, punchedOut: Boolean, secondShift: Boolean,
    scheduled: LocalTime? = null,
): Boolean {
    if (kind == Reminder.HOLIDAY) return holiday
    if (holiday || !workingDay) return false
    return when (kind) {
        Reminder.FIRST, Reminder.URGENT -> !punchedIn && !punchedOut &&
            (scheduled == null || (scheduled < starts && now >= scheduled)) &&
            (now < starts || (scheduled != null && lateMorningReminder(now, starts)))
        Reminder.OUT -> punchedIn && !punchedOut && !secondShift && weekday != DayOfWeek.SATURDAY
        Reminder.SAT -> punchedIn && !punchedOut && !secondShift && weekday == DayOfWeek.SATURDAY
        Reminder.SECOND -> punchedIn && !punchedOut && secondShift
        Reminder.HOLIDAY -> false
    }
}
