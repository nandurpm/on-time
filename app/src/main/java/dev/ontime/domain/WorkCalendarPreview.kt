package dev.ontime.domain

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth

internal enum class PlannedWorkDayKind {
    REGULAR_SHIFT, WEEKLY_OFF, COMPANY_HOLIDAY, SWAPPED_HOLIDAY, WORKING_SUNDAY, EXTENDED_SATURDAY;
}

internal data class PlannedWorkDay(
    val date: LocalDate,
    val kind: PlannedWorkDayKind,
    val start: LocalTime? = null,
    val end: LocalTime? = null,
    val holidayName: String? = null,
    val partnerDate: LocalDate? = null,
) {
    val isScheduledShift: Boolean get() = kind == PlannedWorkDayKind.REGULAR_SHIFT ||
        kind == PlannedWorkDayKind.WORKING_SUNDAY || kind == PlannedWorkDayKind.EXTENDED_SATURDAY
    val isHoliday: Boolean get() = kind == PlannedWorkDayKind.COMPANY_HOLIDAY ||
        kind == PlannedWorkDayKind.SWAPPED_HOLIDAY
}

/** Planning only: an existing punch keeps its recorded rule snapshot, independent of this preview. */
internal fun previewWorkMonth(
    month: YearMonth,
    settings: Map<String, String>,
    enabledHolidays: Map<String, String>,
): List<PlannedWorkDay> {
    val swaps = settings.holidaySwaps()
    val configuredDays = settings.scheduledWorkdays()
    return (1..month.lengthOfMonth()).map { number ->
        val date = month.atDay(number)
        val workingSwap = swaps.firstOrNull { it.isWorkingOverride(date) }
        val replacementSwap = swaps.firstOrNull { it.holiday == date }
        val holiday = enabledHolidays[date.toString()]
        when {
            workingSwap != null -> settings.withDatedSchedule(date).let { dated ->
                if (date == workingSwap.sunday) {
                    dated.dayShift(date, PlannedWorkDayKind.WORKING_SUNDAY, workingSwap.holiday)
                } else {
                    dated.dayShift(date, PlannedWorkDayKind.EXTENDED_SATURDAY, workingSwap.sunday)
                }
            }
            replacementSwap != null -> PlannedWorkDay(
                date, PlannedWorkDayKind.SWAPPED_HOLIDAY, holidayName = holiday, partnerDate = replacementSwap.sunday,
            )
            holiday != null -> PlannedWorkDay(date, PlannedWorkDayKind.COMPANY_HOLIDAY, holidayName = holiday)
            date.dayOfWeek.value !in configuredDays -> PlannedWorkDay(date, PlannedWorkDayKind.WEEKLY_OFF)
            else -> settings.dayShift(date, PlannedWorkDayKind.REGULAR_SHIFT)
        }
    }
}

private fun Map<String, String>.dayShift(
    date: LocalDate,
    kind: PlannedWorkDayKind,
    partnerDate: LocalDate? = null,
): PlannedWorkDay {
    val saturday = date.dayOfWeek == DayOfWeek.SATURDAY
    fun time(key: String, fallback: String) = runCatching { LocalTime.parse(this[key] ?: fallback) }.getOrNull()
    return PlannedWorkDay(
        date, kind,
        start = time(if (saturday) "saturdayStart" else "weekdayStart", "08:15"),
        end = if (saturday) time("saturdayEnd", "15:30") else time("weekdayEnd", "17:00"),
        partnerDate = partnerDate,
    )
}
