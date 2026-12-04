package dev.ontime.ui

import dev.ontime.data.Day
import dev.ontime.domain.DayStatus

internal data class HomeAttendanceTotals(
    val daysWorked: Double,
    val firstAllowanceLeft: Int,
    val secondAllowanceLeft: Int,
    val overtimeMinutes: Int,
)

internal fun homeAttendanceTotals(days: List<Day>, firstLimit: Int, secondLimit: Int): HomeAttendanceTotals {
    val completed = days.filter { it.inAt != null && it.outAt != null }
    return HomeAttendanceTotals(
        daysWorked = completed.sumOf { day ->
            when (day.status) {
                DayStatus.FULL_DAY.name -> 1.0
                DayStatus.HALF_DAY.name -> 0.5
                else -> 0.0
            }
        },
        firstAllowanceLeft = (firstLimit - days.count { it.allowance == 1 }).coerceAtLeast(0),
        secondAllowanceLeft = (secondLimit - days.count { it.allowance == 2 }).coerceAtLeast(0),
        overtimeMinutes = completed.sumOf { it.otMinutes },
    )
}
