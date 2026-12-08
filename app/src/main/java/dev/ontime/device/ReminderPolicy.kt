package dev.ontime.device

import java.time.DayOfWeek
import java.time.Duration
import java.time.LocalTime
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import com.google.gson.JsonParser
import dev.ontime.data.Day
import dev.ontime.domain.PunchShift
import dev.ontime.domain.SECOND_SHIFT_WORK_MINUTES
import dev.ontime.domain.SCHEDULED_SECOND_SHIFT
import dev.ontime.domain.secondShiftFullDayTarget
import dev.ontime.domain.holidaySwaps
import dev.ontime.domain.withDatedSchedule

internal enum class Reminder(val label: String, val defaultTime: String, val defaultEnabled: Boolean = true) {
    FIRST("Morning reminder", "08:05"), URGENT("Urgent morning reminder", "08:12"),
    OUT("Weekday punch out", "17:00"), SAT("Saturday punch out", "15:30"),
    SECOND("Second-shift punch out", "16:01"), HOLIDAY("Holiday greeting", "08:05"),
    LUNCH("Lunch reminder", "12:55")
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
    if (kind == Reminder.SECOND) return null // Scheduled from the saved punch, not a daily time.
    if (kind == Reminder.LUNCH) return LUNCH_TIME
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
    if (kind == Reminder.LUNCH) return punchedIn && now >= LUNCH_TIME &&
        now < LUNCH_TIME.plusMinutes(LUNCH_GRACE_MINUTES)
    if (holiday || !workingDay) return false
    return when (kind) {
        Reminder.FIRST, Reminder.URGENT -> !punchedIn && !punchedOut &&
            (scheduled == null || (scheduled < starts && now >= scheduled)) &&
            (now < starts || (scheduled != null && lateMorningReminder(now, starts)))
        Reminder.OUT -> punchedIn && !punchedOut && !secondShift && weekday != DayOfWeek.SATURDAY
        Reminder.SAT -> punchedIn && !punchedOut && !secondShift && weekday == DayOfWeek.SATURDAY
        Reminder.SECOND -> punchedIn && !punchedOut && secondShift
        Reminder.HOLIDAY, Reminder.LUNCH -> false
    }
}

internal val Reminder.isDeparture: Boolean
    get() = this == Reminder.OUT || this == Reminder.SAT || this == Reminder.SECOND

internal fun savedDepartureTarget(
    kind: Reminder, day: Day?, settings: Map<String, String>, custom: String?,
): Instant? {
    if (!kind.isDeparture || day?.inAt == null || day.outAt != null || day.isHoliday) return null
    if (kind == Reminder.SECOND) return secondShiftReminderInstant(day)
    if (day.secondShift) return null
    val date = LocalDate.parse(day.date)
    val saturday = date.dayOfWeek == DayOfWeek.SATURDAY
    if ((kind == Reminder.SAT) != saturday) return null
    val saved = JsonParser.parseString(day.rules).asJsonObject.entrySet().associate { (key, value) ->
        key to value.asString
    }
    val planned = settings.withDatedSchedule(date)
    val snapshot = if (saved.isEmpty()) planned else saved
    if (date.dayOfWeek.value !in workingDays(snapshot)) return null
    val dated = snapshot["datedSchedule"] == "true" || settings.holidaySwaps().any { it.isWorkingOverride(date) }
    val at = effectiveReminderTime(kind, snapshot, custom.takeUnless { dated }) ?: return null
    return date.atTime(at).atZone(ZoneId.of(day.zone)).toInstant()
}

internal fun secondShiftTarget(inAt: Instant, breakMinutes: Int): Instant =
    inAt.plus(Duration.ofMinutes(SECOND_SHIFT_WORK_MINUTES + breakMinutes.coerceAtLeast(0)))

internal fun secondShiftReminderInstant(day: Day): Instant? {
    val arrival = day.inAt?.let(Instant::ofEpochMilli) ?: return null
    if (!day.secondShift) return null
    val rules = JsonParser.parseString(day.rules).asJsonObject
    if (rules.get("punchShift")?.asString == PunchShift.SECOND_SHIFT.name) {
        if (rules.get(SCHEDULED_SECOND_SHIFT)?.asString == "true") {
            val zone = ZoneId.of(day.zone)
            val target = secondShiftFullDayTarget(arrival.atZone(zone).toLocalTime())
            return LocalDate.parse(day.date).atTime(target).atZone(zone).toInstant()
        }
        return secondShiftTarget(arrival, rules.get("breakMinutes")?.asString?.toIntOrNull() ?: 0)
    }
    // Preserve the applicable policy for open records created before shift selection existed.
    val date = LocalDate.parse(day.date)
    val legacyEnd = LocalTime.parse(rules.get("secondShiftEnd")?.asString ?: "16:00").plusMinutes(1)
    val saturday = date.dayOfWeek == DayOfWeek.SATURDAY
    val regularEnd = LocalTime.parse(rules.get(if (saturday) "saturdayEnd" else "weekdayEnd")?.asString
        ?: if (saturday) "15:30" else "17:00")
    val requireRegularEnd = day.outAt == null || (rules.get("departurePolicyVersion")?.asString?.toIntOrNull() ?: 1) >= 2
    return date.atTime(if (requireRegularEnd) maxOf(legacyEnd, regularEnd) else legacyEnd)
        .atZone(ZoneId.of(day.zone)).toInstant()
}
