package dev.ontime.reports

import dev.ontime.data.*
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import java.time.*
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.flow.*

internal data class Ledger(
    val days: List<Day>, val profile: Profile, val holidays: List<Holiday>,
    val leave: List<Leave>, val corrections: List<Correction>, val settings: Map<String,String>
) {
    val zone get() = ZoneId.of(settings["timezone"] ?: "Asia/Kolkata")
    fun workingDays(rules: Map<String,String>) = (rules["workingDays"] ?: "1,2,3,4,5,6").split(',').mapNotNull { it.trim().toIntOrNull() }.toSet()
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
internal fun ledger(store: Store): Flow<Ledger> = combine(
    combine(store.days, store.profile, store.holidays, ::Records),
    store.leave, store.corrections, store.settings
) { r, l, c, s -> Ledger(r.days, r.profile, r.holidays, l, c, s) }

internal data class DailyLine(val date: LocalDate, val scheduled: Boolean, val holiday: Holiday?, val day: Day?, val leave: Leave?, val rules: Map<String,String>) {
    val leaveConflict get() = day?.let { record -> leave?.let(record::hasLeaveConflict) } == true
    val units get() = when(day?.status) { "FULL_DAY" -> 1.0; "HALF_DAY" -> 0.5; else -> 0.0 }
    fun status(today: LocalDate): String {
        val parts = listOfNotNull(holiday?.name ?: if (!scheduled) "Weekly off" else null,
            day?.let { if(it.status=="OPEN" && date < today) "Missing punch out" else it.status.lowercase().replace('_',' ') }, leave?.let { "${it.type} (${it.halfDays / 2.0} d)" },
            "Leave overlap".takeIf { leaveConflict },
            "Permission unavailable".takeIf { "unappliedPermissionMinutes" in rules })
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
        val rules = if (day == null) ledger.settings else gson.fromJson<Map<String,String>>(day.rules,ruleType)
        val holiday = if (day == null) holidays[key] else if (day.isHoliday) holidays[key] ?: Holiday(key,"Holiday") else null
        DailyLine(date, holiday == null && date.dayOfWeek.value in ledger.workingDays(rules), holiday, day, leaves[key],rules)
    }.toList()
    val elapsed = rows.filter { it.date <= today }
    val scheduled = elapsed.filter { it.scheduled }
    val includesUnfinishedToday = scheduled.any { it.date == today && it.day?.outAt == null && it.leave?.halfDays != 2 }
    val leaveConflicts = rows.count { it.leaveConflict }
    val earned = rows.sumOf { (it.day?.coffHalfDays ?: 0) / 2.0 }
    fun leaveDays(kind: String) = rows.filter { it.leave?.type == kind }.sumOf { it.leave!!.halfDays / 2.0 }
    val full = rows.count { it.units == 1.0 }
    val half = rows.count { it.units == 0.5 }
    val overtime = rows.sumOf { it.day?.otMinutes ?: 0 }
    val worked = rows.sumOf { it.day?.workedMinutes ?: 0 }
    val late = rows.count { it.day?.late == true }
    private val includePaid = ledger.settings["includePaidLeave"].toBoolean()
    val creditedDays = scheduled.sumOf {
        val paid = if (includePaid && !it.leaveConflict && it.leave?.type in setOf("CL","C-OFF")) (it.leave?.halfDays ?: 0) / 2.0 else 0.0
        (it.units + paid).coerceAtMost(1.0)
    }
    val percentage = if (scheduled.isEmpty()) null else 100.0 * creditedDays / scheduled.size
    val trendPercentage get() = percentage.takeIf {
        scheduled.any { line -> line.day?.outAt != null || line.leave != null }
    }
    val hasRecords get() = elapsed.any { it.day != null || it.leave != null }
    val asOf = minOf(end,today)
    val clRemaining = ledger.annualCL - ledger.leave.filter { it.type == "CL" && it.date >= "${start.year}-01-01" && it.date <= asOf.toString() }.sumOf { it.halfDays / 2.0 }
    val coffRemaining = runCatching { compOffRemaining(asOf, ledger.days, ledger.leave) }.getOrNull()
    val audit = ledger.corrections.filter { it.date >= start.toString() && it.date <= end.toString() }
    val formula = "Attendance = credited days / scheduled days through ${asOf} × 100. Full day = 1, half day = 0.5. " +
        (if (includePaid) "Eligible CL and C-OFF credit is included, capped at one day per date." else "Paid leave is excluded.") +
        if (includesUnfinishedToday) " Provisional while today is unfinished." else ""
    fun metrics(): List<List<Any>> = listOf(
        listOf("Leave overlaps to review", leaveConflicts), listOf("Scheduled working days to date",scheduled.size),listOf("Full days present",full),listOf("Half days",half),
        listOf("Late arrivals",late),listOf("First late allowances used",rows.count { it.day?.allowance == 1 }),
        listOf("Second late allowances used",rows.count { it.day?.allowance == 2 }),
        listOf("Holidays",rows.count { it.holiday != null }),listOf("Weekly offs",rows.count { !it.scheduled && it.holiday == null }),
        listOf("CL used (days)",leaveDays("CL")),listOf("CL remaining (days)",clRemaining),listOf("LOP (days)",leaveDays("LOP")),
        listOf("C-OFF earned (days)",earned),listOf("C-OFF used (days)",leaveDays("C-OFF")),
        listOf("C-OFF remaining (days)",coffRemaining ?: "Review leave records"),listOf("Scheduled days in period",rows.count { it.scheduled }),
        listOf("One-hour permissions used",rows.count { it.day?.permissionMinutes == 60 }),
        listOf("Two-hour permissions used",rows.count { it.day?.permissionMinutes == 120 }),
        listOf("Overtime (minutes)",overtime),listOf("Total work (minutes)",worked),
        listOf("Attendance (%)",percentage?.let { Math.round(it*100)/100.0 } ?: "—")
    )
    fun sheets(): LinkedHashMap<String,List<List<Any>>> = linkedMapOf(
        "Monthly Summary" to (listOf(listOf("Measure","Value"),listOf("Period",label),listOf("Employee",ledger.profile.name),
            listOf("Employee ID",ledger.profile.employeeId),listOf("Phone",ledger.profile.phone),listOf("Company",ledger.profile.company),
            ) + listOfNotNull(ledger.profile.designation.trim().takeIf { it.isNotEmpty() }?.let { listOf("Designation", it) }) +
            listOf(listOf("Timezone",ledger.zone.id),listOf("Calculation",formula)) + metrics()),
        "Daily Attendance" to (listOf(listOf("Date","Schedule","IN","OUT","Minutes","Status","Late","Allowance")) + rows.map { r ->
            listOf(r.date.toString(), if(r.scheduled) ledger.schedule(r.date,r.rules) else "", ledger.time(r.day?.inAt,r.day),ledger.time(r.day?.outAt,r.day),
                r.day?.workedMinutes ?: 0,r.status(today), if(r.day?.late == true) "Yes" else "", r.day?.allowance?.takeIf { it > 0 } ?: "") }),
        "Leave & Permissions" to (listOf(listOf("Date","Leave","Leave days","Permission minutes")) +
            rows.filter { it.leave != null || (it.day?.permissionMinutes ?: 0)>0 }.map { listOf(it.date.toString(),it.leave?.type ?: "",(it.leave?.halfDays ?: 0)/2.0,it.day?.permissionMinutes ?: 0) }),
        "Overtime & C-OFF" to (listOf(listOf("Date","Classification","OT minutes","C-OFF earned (days)","C-OFF used (days)")) +
            rows.filter { (it.day?.otMinutes ?: 0)>0 || !it.day?.extraWork.isNullOrBlank() || it.leave?.type=="C-OFF" }.map {
                listOf(it.date.toString(),it.day?.extraWork ?: "",it.day?.otMinutes ?: 0,(it.day?.coffHalfDays ?: 0)/2.0,if(it.leave?.type=="C-OFF") it.leave.halfDays/2.0 else 0.0) }),
        "Corrections History" to (listOf(listOf("Work date","Modified at","Original IN","Original OUT","New IN","New OUT","Reason")) +
            audit.map { listOf(it.date, Instant.ofEpochMilli(it.at).atZone(ledger.zone).toLocalDateTime().toString(),
                ledger.time(it.originalIn,byDate[it.date]),ledger.time(it.originalOut,byDate[it.date]),
                ledger.time(it.correctedIn,byDate[it.date]),ledger.time(it.correctedOut,byDate[it.date]),it.reason) })
    )
}
