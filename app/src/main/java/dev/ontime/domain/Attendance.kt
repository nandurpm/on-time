package dev.ontime.domain

import java.time.DayOfWeek
import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit

enum class DayStatus { BLOCKED, OPEN, ABSENT, FULL_DAY, HALF_DAY, EXTRA_WORK }
enum class Allowance { FIRST, SECOND }
enum class Permission(val minutes: Int) { ONE_HOUR(60), TWO_HOURS(120) }
enum class ExtraWork { OT, C_OFF }

data class AttendancePolicy(
    val start: LocalTime = LocalTime.of(8, 15),
    val weekdayEnd: LocalTime = LocalTime.of(17, 0),
    val saturdayEnd: LocalTime = LocalTime.of(15, 30),
    val weekdayEarly: LocalTime = LocalTime.of(14, 0),
    val saturdayEarly: LocalTime = LocalTime.of(12, 45),
    val firstGraceMinutes: Int = 5,
    val secondGraceMinutes: Int = 15,
    val firstLimit: Int = 3,
    val secondLimit: Int = 3,
    val latestStart: LocalTime = LocalTime.of(12, 30),
    val secondShiftStart: LocalTime = LocalTime.of(11, 30),
    val secondShiftEnd: LocalTime = LocalTime.of(16, 0),
    val secondShiftEnabled: Boolean = true,
    val saturdayOtStart: LocalTime = LocalTime.of(15, 30),
    val saturdayOtMinimum: Int = 60,
    val weekdayOtMinimum: Int = 60,
    val breakMinutes: Int = 0,
    val workingDays: Set<DayOfWeek> = DayOfWeek.values().toSet() - DayOfWeek.SUNDAY,
    val requireShiftEnd: Boolean = true
) {
    init {
        require(firstGraceMinutes in 0..secondGraceMinutes && secondGraceMinutes <= 1440)
        require(listOf(firstLimit, secondLimit, saturdayOtMinimum, weekdayOtMinimum, breakMinutes).all { it >= 0 })
    }

    fun end(date: LocalDate) = if (date.dayOfWeek == DayOfWeek.SATURDAY) saturdayEnd else weekdayEnd
}

data class MonthlyUsage(
    val first: Int = 0, val second: Int = 0,
    val oneHour: Boolean = false, val twoHours: Boolean = false, val corrections: Int = 0
) {
    fun withDay(day: DayResult) = copy(
        first = first + if (day.allowance == Allowance.FIRST) 1 else 0,
        second = second + if (day.allowance == Allowance.SECOND) 1 else 0,
        oneHour = oneHour || day.permission == Permission.ONE_HOUR,
        twoHours = twoHours || day.permission == Permission.TWO_HOURS
    )
}

data class DayResult(
    val status: DayStatus,
    val late: Boolean = false,
    val workedMinutes: Long = 0,
    val overtimeMinutes: Long = 0,
    val allowance: Allowance? = null,
    val permission: Permission? = null,
    val secondShift: Boolean = false,
    val extra: ExtraWork? = null
) {
    val units: Double get() = when (status) {
        DayStatus.FULL_DAY -> 1.0
        DayStatus.HALF_DAY -> 0.5
        else -> 0.0
    }
}

enum class PunchShift { REGULAR, HALF_DAY, SECOND_SHIFT }

const val SECOND_SHIFT_WORK_MINUTES = 495L

private val firstSecondShiftStart = LocalTime.of(11, 30)
private val lastSecondShiftStart = LocalTime.of(12, 30)
internal const val SCHEDULED_SECOND_SHIFT = "scheduledSecondShift"

fun punchInCutoff(configured: LocalTime): LocalTime = minOf(configured, lastSecondShiftStart)

/** Punch In after this time (and up to the Punch In cutoff) must choose Half Day or Second Shift. */
val SHIFT_CHOICE_AFTER: LocalTime = LocalTime.of(8, 30)

fun requiresShiftChoice(arrival: LocalTime, cutoff: LocalTime = lastSecondShiftStart): Boolean =
    arrival.truncatedTo(ChronoUnit.MINUTES) > SHIFT_CHOICE_AFTER &&
        !isAfterPunchInCutoff(arrival, punchInCutoff(cutoff))

fun secondShiftFullDayTarget(arrival: LocalTime): LocalTime {
    val slot = if (isAfterPunchInCutoff(arrival, firstSecondShiftStart)) lastSecondShiftStart else firstSecondShiftStart
    return slot.plusMinutes(SECOND_SHIFT_WORK_MINUTES)
}

fun isAfterPunchInCutoff(arrival: LocalTime, cutoff: LocalTime): Boolean =
    arrival.truncatedTo(ChronoUnit.MINUTES) > cutoff

object AttendanceEngine {
    fun eligiblePermissions(date: LocalDate, at: LocalTime, used: MonthlyUsage, policy: AttendancePolicy): List<Permission> {
        return eligiblePermissions(at, policy.end(date), used)
    }

    fun eligiblePermissions(at: LocalTime, target: LocalTime, used: MonthlyUsage): List<Permission> {
        val shortfall = Duration.between(at, target)
        if (shortfall.isNegative || shortfall.isZero) return emptyList()
        return Permission.values().filter {
            shortfall <= Duration.ofMinutes(it.minutes.toLong()) &&
                !(if (it == Permission.ONE_HOUR) used.oneHour else used.twoHours)
        }
    }

    fun evaluate(
        date: LocalDate, start: LocalTime, end: LocalTime?,
        used: MonthlyUsage = MonthlyUsage(), policy: AttendancePolicy = AttendancePolicy(),
        holiday: Boolean = false, permission: Permission? = null, extra: ExtraWork? = null,
        shift: PunchShift? = null, elapsed: Duration? = null, overnight: Boolean = false,
        scheduledSecondShift: Boolean = true, wholeHourOvertime: Boolean = true,
        regularOvertimeMinutes: Long? = null
    ): DayResult {
        require(end == null || (elapsed?.let { !it.isNegative } ?: (overnight || end >= start))) { "Punch Out must follow Punch In." }
        fun creditedOvertime(minutes: Long, minimum: Int = 0): Long = when {
            minutes < minimum -> 0
            wholeHourOvertime -> minutes / 60 * 60
            else -> minutes
        }

        val arrival = start.truncatedTo(ChronoUnit.MINUTES)
        val worked = end?.let { ((elapsed ?: Duration.between(start, it)).toMinutes() - policy.breakMinutes).coerceAtLeast(0) } ?: 0
        if (holiday || date.dayOfWeek !in policy.workingDays) {
            return if (end == null) DayResult(DayStatus.OPEN) else DayResult(
                DayStatus.EXTRA_WORK, workedMinutes = worked,
                overtimeMinutes = if (extra == ExtraWork.OT) creditedOvertime(worked) else 0, extra = extra
            )
        }
        if (shift !in setOf(PunchShift.SECOND_SHIFT, PunchShift.HALF_DAY) && isAfterPunchInCutoff(start, policy.latestStart)) {
            return DayResult(DayStatus.BLOCKED)
        }
        if (shift == PunchShift.SECOND_SHIFT && scheduledSecondShift) {
            if (isAfterPunchInCutoff(start, punchInCutoff(policy.latestStart))) return DayResult(DayStatus.BLOCKED)
            if (end == null) return DayResult(DayStatus.OPEN, secondShift = true)
            val target = secondShiftFullDayTarget(arrival)
            val applied = permission?.takeIf {
                !overnight && end >= policy.end(date) && it in eligiblePermissions(end, target, used)
            }
            val adjustedTarget = target.minusMinutes(applied?.minutes?.toLong() ?: 0)
            val status = when {
                !overnight && end < policy.end(date) -> DayStatus.ABSENT
                overnight || end >= adjustedTarget -> DayStatus.FULL_DAY
                else -> DayStatus.HALF_DAY
            }
            val overtime = (worked - SECOND_SHIFT_WORK_MINUTES).coerceAtLeast(0)
            val minimum = if (date.dayOfWeek == DayOfWeek.SATURDAY) policy.saturdayOtMinimum else policy.weekdayOtMinimum
            return DayResult(status, workedMinutes = worked, secondShift = true, permission = applied,
                overtimeMinutes = creditedOvertime(overtime, minimum))
        }
        if (shift == PunchShift.SECOND_SHIFT || shift == PunchShift.HALF_DAY) {
            val second = shift == PunchShift.SECOND_SHIFT
            if (end == null) return DayResult(DayStatus.OPEN, late = !second, secondShift = second)
            val overtime = (worked - SECOND_SHIFT_WORK_MINUTES).coerceAtLeast(0)
            val minimum = if (date.dayOfWeek == DayOfWeek.SATURDAY) policy.saturdayOtMinimum else policy.weekdayOtMinimum
            return DayResult(
                if (second && worked >= SECOND_SHIFT_WORK_MINUTES) DayStatus.FULL_DAY else DayStatus.HALF_DAY,
                late = !second, workedMinutes = worked, secondShift = second,
                overtimeMinutes = if (second) creditedOvertime(overtime, minimum) else 0,
            )
        }
        val lateBy = Duration.between(policy.start, arrival).toMinutes()
        val late = lateBy > 0
        val allowance = when {
            !late -> null
            lateBy <= policy.firstGraceMinutes && used.first < policy.firstLimit -> Allowance.FIRST
            lateBy <= policy.secondGraceMinutes && used.second < policy.secondLimit -> Allowance.SECOND
            else -> null
        }
        val secondShift = shift == null && policy.secondShiftEnabled && arrival == policy.secondShiftStart
        if (end == null) return DayResult(DayStatus.OPEN, late, allowance = allowance, secondShift = secondShift)
        val applied = permission?.also {
            require(it in eligiblePermissions(date, end, used, policy)) { "Permission unavailable for this departure." }
        }
        val saturday = date.dayOfWeek == DayOfWeek.SATURDAY
        val cutoff = if (policy.requireShiftEnd) policy.end(date)
            else if (saturday) policy.saturdayEarly else policy.weekdayEarly
        val departureCovered = overnight || end >= cutoff || applied != null
        val present = if (secondShift) (overnight || end > policy.secondShiftEnd) && (!policy.requireShiftEnd || departureCovered)
            else (!late || allowance != null) && departureCovered
        val otFrom = maxOf(start, if (saturday) policy.saturdayOtStart else policy.weekdayEnd)
        val ot = (regularOvertimeMinutes ?: (Duration.between(otFrom, end).toMinutes() + if (overnight) 1440 else 0)).coerceAtLeast(0)
        val minimum = if (saturday) policy.saturdayOtMinimum else policy.weekdayOtMinimum
        return DayResult(if (present) DayStatus.FULL_DAY else DayStatus.HALF_DAY, late, worked,
            creditedOvertime(ot, minimum), allowance, applied, secondShift)
    }

    internal fun elapsedRegularOvertime(start: ZonedDateTime, end: ZonedDateTime, threshold: LocalTime): Long {
        val scheduled = start.toLocalDate().atTime(threshold).atZone(start.zone).toInstant()
        return Duration.between(maxOf(start.toInstant(), scheduled), end.toInstant()).toMinutes()
    }

    fun usageBefore(date: LocalDate, history: Map<LocalDate, DayResult>): MonthlyUsage =
        history.filterKeys { it < date && YearMonth.from(it) == YearMonth.from(date) }
            .values.fold(MonthlyUsage()) { used, day -> used.withDay(day) }
}

enum class LeaveKind { CL, C_OFF, LOP }
data class LeaveEntry(val date: LocalDate, val kind: LeaveKind, val days: Double) {
    init { require(days == 0.5 || days == 1.0) }
}

data class CompCredit(val earned: LocalDate, val days: Double, val validThrough: LocalDate? = null) {
    init { require(days.isFinite() && days > 0 && (validThrough == null || validThrough >= earned)) }
}

object LeaveLedger {
    fun casualRemaining(date: LocalDate, entries: List<LeaveEntry>, annual: Double = 15.0): Double =
        annual - entries.filter { it.kind == LeaveKind.CL && it.date.year == date.year && it.date <= date }.sumOf { it.days }

    data class CompBalance(val remaining: Double, val unfundedDates: Set<LocalDate>)

    fun compRemaining(date: LocalDate, credits: List<CompCredit>, entries: List<LeaveEntry>): Double {
        val result = reconcileCompOff(date, credits, entries)
        require(result.unfundedDates.isEmpty()) { "C-OFF balance insufficient on ${result.unfundedDates.first()}." }
        return result.remaining
    }

    /** Reserve whole leave entries in work-date order, using credits with the earliest expiry first. */
    fun reconcileCompOff(date: LocalDate, credits: List<CompCredit>, entries: List<LeaveEntry>): CompBalance {
        val ordered = credits.sortedWith(compareBy({ it.validThrough ?: LocalDate.MAX }, { it.earned }))
        val balance = ordered.map { it.days }.toMutableList()
        fun eligible(i: Int, day: LocalDate) = ordered[i].earned <= day && (ordered[i].validThrough ?: LocalDate.MAX) >= day
        val unfunded = linkedSetOf<LocalDate>()
        for (entry in entries.filter { it.kind == LeaveKind.C_OFF && it.date <= date }.sortedBy { it.date }) {
            val available = ordered.indices.filter { eligible(it, entry.date) }
            if (available.sumOf { balance[it] } + 1e-9 < entry.days) {
                unfunded += entry.date
                continue
            }
            var debit = entry.days
            for (i in available) {
                val amount = minOf(debit, balance[i])
                balance[i] -= amount
                debit -= amount
            }
        }
        return CompBalance(ordered.indices.filter { eligible(it, date) }.sumOf { balance[it] }, unfunded)
    }
}

object CorrectionPolicy {
    const val MONTHLY_LIMIT = 5

    fun validate(date: LocalDate, reason: String, existingActionDates: List<LocalDate>, limit: Int = MONTHLY_LIMIT) {
        require(reason.isNotBlank()) { "Enter a correction reason." }
        require(existingActionDates.count { YearMonth.from(it) == YearMonth.from(date) } < limit) {
            "Monthly correction limit reached."
        }
    }
}
