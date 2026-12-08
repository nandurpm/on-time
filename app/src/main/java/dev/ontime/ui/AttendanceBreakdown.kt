package dev.ontime.ui

import dev.ontime.data.Day
import dev.ontime.domain.DayStatus
import java.time.LocalDate

internal data class AttendanceBreakdown(
    val fullDays: Int,
    val halfDays: Int,
    val lateArrivals: Int,
    val openToday: Int,
    val missingPunchOut: Int,
    val completedExtraWorkDays: Int,
    val recordedOvertimeMinutes: Long,
) {
    val workedHalfDays: Int get() = fullDays * 2 + halfDays
}

internal fun attendanceBreakdown(monthRows: List<Day>, today: LocalDate): AttendanceBreakdown {
    // The database has one row per date. Consume the existing results; do not infer
    // or recalculate attendance rules from punch times, leave, or the work schedule.
    val rows = monthRows.mapNotNull { day ->
        val date = runCatching { LocalDate.parse(day.date) }.getOrNull() ?: return@mapNotNull null
        if (date <= today) day to date else null
    }
    val completed = rows.map { it.first }.filter { it.inAt != null && it.outAt != null }
    val unclosed = rows.filter { (day, _) -> day.inAt != null && day.outAt == null }
    return AttendanceBreakdown(
        fullDays = completed.count { it.status == DayStatus.FULL_DAY.name },
        halfDays = completed.count { it.status == DayStatus.HALF_DAY.name },
        lateArrivals = rows.count { (day, _) -> day.inAt != null && day.late },
        openToday = unclosed.count { (_, date) -> date == today },
        missingPunchOut = unclosed.count { (_, date) -> date < today },
        completedExtraWorkDays = completed.count { it.status == DayStatus.EXTRA_WORK.name },
        recordedOvertimeMinutes = completed.sumOf { it.otMinutes.toLong() },
    )
}
