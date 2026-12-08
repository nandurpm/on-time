package dev.ontime.domain

import java.time.DayOfWeek
import java.time.LocalDate

internal const val HOLIDAY_SWAPS_KEY = "holidaySwaps"
private const val DEFAULT_WORKDAYS = "1,2,3,4,5,6"

internal data class HolidaySwap(
    val sunday: LocalDate,
    val holiday: LocalDate,
    val extendSaturday: Boolean,
) {
    val saturday: LocalDate get() = sunday.minusDays(1)
    val affected: Set<LocalDate> get() = setOf(sunday, holiday) +
        if (extendSaturday) setOf(saturday) else emptySet()

    init {
        require(sunday.dayOfWeek == DayOfWeek.SUNDAY) { "Choose a Sunday for the working shift." }
        require(sunday != holiday && sunday.minusDays(1) != holiday) {
            "The replacement holiday must be a different date from that weekend."
        }
    }

    fun isWorkingOverride(date: LocalDate) = date == sunday || (extendSaturday && date == saturday)
}

internal fun encodeHolidaySwaps(swaps: List<HolidaySwap>): String {
    require(swaps.sumOf { it.affected.size } == swaps.flatMap { it.affected }.toSet().size) {
        "These dates overlap another holiday swap."
    }
    return swaps.sortedBy { it.sunday }.joinToString("\n") {
        "${it.sunday}|${it.holiday}|${if (it.extendSaturday) 1 else 0}"
    }
}

internal fun decodeHolidaySwaps(value: String?): List<HolidaySwap> {
    if (value.isNullOrEmpty()) return emptyList()
    return value.lineSequence().map {
        val fields = it.split('|')
        require(fields.size == 3 && fields[2] in setOf("0", "1")) { "Invalid holiday swap." }
        HolidaySwap(LocalDate.parse(fields[0]), LocalDate.parse(fields[1]), fields[2] == "1")
    }.toList().also { encodeHolidaySwaps(it) }
}

internal fun Map<String, String>.holidaySwaps(): List<HolidaySwap> =
    runCatching { decodeHolidaySwaps(this[HOLIDAY_SWAPS_KEY]) }.getOrDefault(emptyList())

internal fun Map<String, String>.scheduledWorkdays(): Set<Int> =
    (this["workingDays"] ?: DEFAULT_WORKDAYS).split(',')
        .mapNotNull { it.trim().toIntOrNull()?.takeIf { value -> value in 1..7 } }.toSet()

/** Project the schedule only for this date. Persist the result, not the plan, into a new Day. */
internal fun Map<String, String>.withDatedSchedule(date: LocalDate): Map<String, String> {
    val swap = holidaySwaps().firstOrNull { it.isWorkingOverride(date) } ?: return this
    val weekdays = (scheduledWorkdays() + date.dayOfWeek.value).sorted().joinToString(",")
    return this + if (date == swap.sunday) {
        mapOf("workingDays" to weekdays, "weekdayStart" to "08:15", "weekdayEnd" to "15:30")
    } else {
        // Overtime starts at the extended shift end, not the recurring Saturday end.
        mapOf("workingDays" to weekdays, "saturdayEnd" to "17:00", "saturdayOtStart" to "17:00")
    }
}

/** Merge by working Sunday, rejecting divergent edits of one swap and overlaps between swaps. */
internal fun mergeHolidaySwaps(base: String, local: String, remote: String): String {
    val before = decodeHolidaySwaps(base).associateBy { it.sunday }
    val ours = decodeHolidaySwaps(local).associateBy { it.sunday }
    val theirs = decodeHolidaySwaps(remote).associateBy { it.sunday }
    return encodeHolidaySwaps((before.keys + ours.keys + theirs.keys).mapNotNull { date ->
        when {
            ours[date] == theirs[date] -> ours[date]
            ours[date] == before[date] -> theirs[date]
            theirs[date] == before[date] -> ours[date]
            else -> error("Both devices changed the swap for $date.")
        }
    })
}
