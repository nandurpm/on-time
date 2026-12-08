package dev.ontime.reports

import dev.ontime.domain.withDatedSchedule
import dev.ontime.data.*
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import java.time.*
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.flow.*

internal data class Ledger(
    val days: List<Day>, val profile: Profile, val holidays: List<Holiday>,
    val leave: List<Leave>, val corrections: List<Correction>, val settings: Map<String,String>, val installedOn: LocalDate? = null,
) {
    val zone get() = ZoneId.of(settings["timezone"] ?: "Asia/Kolkata")
    fun workingDays(rules: Map<String,String>) = (rules["workingDays"] ?: "1,2,3,4,5,6").split(',').mapNotNull { it.trim().toIntOrNull() }.toSet()
    val unfundedCompOffDates by lazy { compOffBalance(LocalDate.MAX, days, leave).unfundedDates }
    val trackingStart by lazy { installedOn?.let { attendanceTrackingStart(it, days, leave) } }
    val annualCL get() = settings["annualCL"]?.toDoubleOrNull() ?: 15.0
    fun time(ms: Long?, day: Day? = null): String {
        val stamp = ms ?: return ""
        val local = Instant.ofEpochMilli(stamp).atZone(day?.let { ZoneId.of(it.zone) } ?: zone)
        val time = local.format(DateTimeFormatter.ofPattern("HH:mm"))
        return if (day != null && local.toLocalDate().toString() > day.date) "$time (next day)" else time
    }
    fun schedule(date: LocalDate, rules: Map<String,String>): String {
        val saturday = date.dayOfWeek == DayOfWeek.SATURDAY
        val prefix = if (saturday) "saturday" else "weekday"
        val start = rules[prefix + "Start"] ?: "08:15"
        val end = rules[prefix + "End"] ?: if (saturday) "15:30" else "17:00"
        return "$start–$end"
    }
}

private data class Records(val days: List<Day>, val profile: Profile, val holidays: List<Holiday>)
internal fun ledger(store: Store, installedAt: Long): Flow<Ledger> = combine(
    combine(store.days, store.profile, store.holidays, ::Records),
    store.leave, store.corrections, store.settings
) { r, l, c, s -> val zone = ZoneId.of(s["timezone"] ?: "Asia/Kolkata")
    Ledger(r.days, r.profile, r.holidays, l, c, s, Instant.ofEpochMilli(installedAt).atZone(zone).toLocalDate())
}

private val exportDateFormat = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)
internal const val REPORT_SUMMARY = "Summary"
internal const val REPORT_DAILY = "Daily Attendance"
internal const val REPORT_LEAVE = "Leave & Permissions"
internal const val REPORT_EXTRA = "Overtime & C-OFF"
internal const val REPORT_CORRECTIONS = "Corrections History"

internal fun exportDuration(minutes: Int): String = "${minutes / 60} h ${minutes % 60} min"

private fun leaveLabel(kind: String): String = when (kind) {
    "CL" -> "Casual leave"
    "C-OFF" -> "Compensatory off"
    "LOP" -> "Loss of pay"
    else -> kind
}

internal data class DailyLine(val date: LocalDate, val scheduled: Boolean, val holiday: Holiday?, val day: Day?, val leave: Leave?, val rules: Map<String,String>, val unfundedCompOff: Boolean = false) {
    val leaveConflict get() = day?.let { record -> leave?.let(record::hasLeaveConflict) } == true
    val units get() = when(day?.status) { "FULL_DAY" -> 1.0; "HALF_DAY" -> 0.5; else -> 0.0 }
    fun status(today: LocalDate): String {
        val punchStatus = when (day?.status) {
            null -> null
            "OPEN" -> if (date < today) "Missing punch out" else "In progress"
            "FULL_DAY" -> "Full day"
            "HALF_DAY" -> "Half day"
            "ABSENT" -> "Absent"
            "EXTRA_WORK" -> "Extra work"
            "BLOCKED" -> "Blocked"
            else -> day.status.lowercase(Locale.ENGLISH).replace('_', ' ')
        }
        val parts = listOfNotNull(
            holiday?.name ?: if (!scheduled) "Weekly off" else null,
            punchStatus,
            leave?.let { "${leaveLabel(it.type)} (${it.halfDays / 2.0} d)" },
            "Leave overlap".takeIf { leaveConflict },
            "C-OFF credit unavailable".takeIf { unfundedCompOff },
            "Permission unavailable".takeIf { "unappliedPermissionMinutes" in rules },
        )
        return parts.joinToString(" · ").ifEmpty { if (date < today) "No record" else "Scheduled" }
    }
}

internal data class PeriodReport(val ledger: Ledger, val start: LocalDate, val end: LocalDate, val today: LocalDate) {
    val label = if (start.month == Month.JANUARY && end.month == Month.DECEMBER) start.year.toString() else
        start.format(DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ENGLISH))
    private val byDate = ledger.days.associateBy { it.date }
    private val holidays = ledger.holidays.filter { it.enabled }.associateBy { it.date }
    private val leaves = ledger.leave.associateBy { it.date }
    private val ruleType = object : TypeToken<Map<String,String>>() {}.type
    private val gson=Gson()
    val rows = generateSequence(start) { it.plusDays(1) }.takeWhile { it <= end }.map { date ->
        val key = date.toString()
        val day = byDate[key]
        val rules = if (day == null) ledger.settings.withDatedSchedule(date) else gson.fromJson<Map<String,String>>(day.rules,ruleType)
        val holiday = if (day == null) holidays[key] else if (day.isHoliday) holidays[key] ?: Holiday(key,"Holiday") else null
        DailyLine(date, holiday == null && date.dayOfWeek.value in ledger.workingDays(rules), holiday, day, leaves[key], rules, date in ledger.unfundedCompOffDates)
    }.toList()
    val elapsed = rows.filter { it.date <= today }
    val scheduled = elapsed.filter { it.scheduled && (ledger.trackingStart?.let { start -> it.date >= start } ?: true) }
    val includesUnfinishedToday = scheduled.any { it.date == today && it.day?.outAt == null && it.leave?.halfDays != 2 }
    val leaveConflicts = rows.count { it.leaveConflict }
    val earned = rows.sumOf { (it.day?.coffHalfDays ?: 0) / 2.0 }
    fun leaveDays(kind: String) = rows.filter { it.leave?.type == kind && !it.leaveConflict && !it.unfundedCompOff }.sumOf { it.leave!!.halfDays / 2.0 }
    val full = rows.count { it.units == 1.0 }
    val half = rows.count { it.units == 0.5 }
    val overtime = rows.sumOf { it.day?.otMinutes ?: 0 }
    val worked = rows.sumOf { it.day?.workedMinutes ?: 0 }
    val late = rows.count { it.day?.late == true }
    private val includePaid = ledger.settings["includePaidLeave"].toBoolean()
    val creditedDays = scheduled.sumOf {
        val paid = if (includePaid && !it.leaveConflict && !it.unfundedCompOff && it.leave?.type in setOf("CL","C-OFF")) (it.leave?.halfDays ?: 0) / 2.0 else 0.0
        (it.units + paid).coerceAtMost(1.0)
    }
    val percentage = if (scheduled.isEmpty()) null else 100.0 * creditedDays / scheduled.size
    val trendPercentage get() = percentage.takeIf {
        scheduled.any { line -> line.day?.outAt != null || line.leave != null }
    }
    val hasRecords get() = elapsed.any { it.day != null || it.leave != null }
    val asOf = minOf(end,today)
    val exportPeriod = "${start.format(exportDateFormat)} to ${end.format(exportDateFormat)}"
    val exportAsOf = asOf.format(exportDateFormat)
    val exportStatus = when {
        !hasRecords -> "No punches or leave recorded"
        includesUnfinishedToday -> "Provisional while today is unfinished"
        asOf < end -> "Period in progress"
        else -> "Period ended"
    }
    val missingPunchOuts = elapsed.count { it.date < today && it.day?.inAt != null && it.day.outAt == null }
    val clRemaining = ledger.annualCL - ledger.leave.filter {
        it.type == "CL" && it.date >= "${start.year}-01-01" && it.date <= asOf.toString() &&
            byDate[it.date]?.hasLeaveConflict(it) != true
    }.sumOf { it.halfDays / 2.0 }
    val coffRemaining = runCatching { compOffRemaining(asOf, ledger.days, ledger.leave) }.getOrNull()
    val audit = ledger.corrections.filter { it.date >= start.toString() && it.date <= end.toString() }
    val formula = "Attendance = credited days / scheduled days through ${asOf} × 100. Full day = 1, half day = 0.5. " +
        (if (includePaid) "Eligible CL and C-OFF credit is included, capped at one day per date." else "Paid leave is excluded.") +
        if (includesUnfinishedToday) " Provisional while today is unfinished." else ""
    fun metrics(): List<List<Any>> = listOf(
        listOf("Attendance (%)", percentage?.let { Math.round(it * 100) / 100.0 } ?: "—"),
        listOf("Credited attendance days", creditedDays),
        listOf("Scheduled working days to date", scheduled.size),
        listOf("Full days present", full),
        listOf("Half days", half),
        listOf("Total work (minutes)", worked),
        listOf("Overtime (minutes)", overtime),
        listOf("Late arrivals", late),
        listOf("Missing punch outs to review", missingPunchOuts),
        listOf("Leave overlaps to review", leaveConflicts),
        listOf("Unfunded C-OFF entries to review", rows.count { it.unfundedCompOff }),
        listOf("First late-allowance band used", rows.count { it.day?.allowance == 1 }),
        listOf("Second late-allowance band used", rows.count { it.day?.allowance == 2 }),
        listOf("Holidays in period", rows.count { it.holiday != null }),
        listOf("Weekly offs in period", rows.count { !it.scheduled && it.holiday == null }),
        listOf("Casual leave used (days)", leaveDays("CL")),
        listOf("Casual leave remaining (days)", clRemaining),
        listOf("Loss of pay (days)", leaveDays("LOP")),
        listOf("Compensatory off earned (days)", earned),
        listOf("Compensatory off used (days)", leaveDays("C-OFF")),
        listOf("Compensatory off remaining (days)", coffRemaining ?: "Review leave records"),
        listOf("Scheduled days in period", rows.count { it.scheduled }),
        listOf("One-hour permissions used", rows.count { it.day?.permissionMinutes == 60 }),
        listOf("Two-hour permissions used", rows.count { it.day?.permissionMinutes == 120 }),
    )

    fun sheets(): LinkedHashMap<String, List<List<Any>>> = linkedMapOf(
        REPORT_SUMMARY to (listOf(
            listOf("Measure", "Value"),
            listOf("Report period", exportPeriod),
            listOf("Attendance through", exportAsOf),
            listOf("Report status", exportStatus),
            listOf("Reporting time zone", ledger.zone.id),
        ) + listOf(
            "Employee" to ledger.profile.name, "Employee ID" to ledger.profile.employeeId,
            "Phone" to ledger.profile.phone, "Company" to ledger.profile.company,
            "Designation" to ledger.profile.designation,
        ).mapNotNull { (key, value) -> value.trim().takeIf(String::isNotEmpty)?.let { listOf(key, it) } } +
            metrics() + listOf(
            listOf("How attendance is calculated", formula),
            listOf("Terms", "CL = casual leave; C-OFF = compensatory off; LOP = loss of pay; OT = overtime. Totals use saved records. Punch times use each record’s work time zone."),
        )),
        REPORT_DAILY to (listOf(listOf("Work date", "Scheduled hours", "Punch in", "Punch out", "Work (min)", "Status", "Late", "Allowance")) +
            rows.map { r ->
                listOf(r.date.toString(), if (r.scheduled) ledger.schedule(r.date, r.rules) else "",
                    ledger.time(r.day?.inAt, r.day), ledger.time(r.day?.outAt, r.day),
                    r.day?.takeIf { it.outAt != null }?.workedMinutes ?: "", r.status(today), if (r.day?.late == true) "Yes" else "",
                    when (r.day?.allowance) { 1 -> "First band"; 2 -> "Second band"; else -> "" })
            }),
        REPORT_LEAVE to (listOf(listOf("Work date", "Leave type", "Leave (days)", "Permission (min)")) +
            rows.filter { it.leave != null || (it.day?.permissionMinutes ?: 0) > 0 }.map {
                val label = it.leave?.type?.let(::leaveLabel).orEmpty()
                listOf(it.date.toString(), when { it.leaveConflict -> "$label (review overlap)"; it.unfundedCompOff -> "$label (credit unavailable)"; else -> label },
                    (it.leave?.halfDays ?: 0) / 2.0, it.day?.permissionMinutes ?: 0)
            }),
        REPORT_EXTRA to (listOf(listOf("Work date", "Classification", "Overtime (min)", "C-OFF earned (days)", "C-OFF used (days)")) +
            rows.filter { (it.day?.otMinutes ?: 0) > 0 || !it.day?.extraWork.isNullOrBlank() || it.leave?.type == "C-OFF" }.map {
                val classification = when (it.day?.extraWork) {
                    "OT" -> "Overtime"
                    "C_OFF", "C-OFF" -> "Compensatory off"
                    else -> it.day?.extraWork.orEmpty()
                }
                listOf(it.date.toString(), classification, it.day?.otMinutes ?: 0,
                    (it.day?.coffHalfDays ?: 0) / 2.0,
                    if (it.leave?.type == "C-OFF" && !it.leaveConflict && !it.unfundedCompOff) it.leave.halfDays / 2.0 else 0.0)
            }),
        REPORT_CORRECTIONS to (listOf(listOf("Work date", "Modified at", "Original in", "Original out", "Corrected in", "Corrected out", "Reason")) +
            audit.map { listOf(it.date, Instant.ofEpochMilli(it.at).atZone(ledger.zone).toLocalDateTime().toString(),
                ledger.time(it.originalIn, byDate[it.date]), ledger.time(it.originalOut, byDate[it.date]),
                ledger.time(it.correctedIn, byDate[it.date]), ledger.time(it.correctedOut, byDate[it.date]), it.reason) }),
    )
}
