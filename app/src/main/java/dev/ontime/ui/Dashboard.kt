package dev.ontime.ui

import dev.ontime.domain.withDatedSchedule
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DateRange
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.heading
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.horizontalScroll
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import dev.ontime.data.*
import dev.ontime.device.*
import dev.ontime.domain.AttendanceEngine
import dev.ontime.domain.AttendancePolicy
import dev.ontime.domain.MonthlyUsage
import dev.ontime.domain.SCHEDULED_SECOND_SHIFT
import dev.ontime.domain.punchInCutoff
import dev.ontime.domain.secondShiftFullDayTarget
import dev.ontime.domain.PunchShift
import dev.ontime.domain.isAfterPunchInCutoff
import dev.ontime.domain.requiresShiftChoice
import java.time.*
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.delay

internal fun clockFormatFor(context: android.content.Context): DateTimeFormatter =
    DateTimeFormatter.ofPattern(
        if (android.text.format.DateFormat.is24HourFormat(context)) "HH:mm" else "h:mm a",
        Locale.getDefault(),
    )

internal fun formatPunchTime(epoch: Long?, zone: ZoneId, clockFormat: DateTimeFormatter): String =
    epoch?.let { Instant.ofEpochMilli(it).atZone(zone).format(clockFormat) } ?: "—"

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Dashboard(
    activity: FragmentActivity,
    store: Store,
    settings: Map<String, String>,
    zone: ZoneId,
    busy: Boolean,
    run: RunAction,
    openProfile: () -> Unit,
    openHistory: (String) -> Unit,
) {
    val clockFormat = clockFormatFor(activity)
    fun displayTime(epoch: Long?, workZone: ZoneId) = formatPunchTime(epoch, workZone, clockFormat)
    val profile by store.profile.collectAsState(initial = Profile())
    val loadedDays by store.days.collectAsState<List<Day>, List<Day>?>(initial = null)
    val daysLoaded = loadedDays != null
    val days = loadedDays.orEmpty()
    val leaves by store.leave.collectAsState(initial = emptyList())
    val holidays by store.holidays.collectAsState(initial = emptyList())
    val now by
        produceState(ZonedDateTime.now(zone), zone) {
            while (true) {
                value = ZonedDateTime.now(zone)
                delay(5000)
            }
        }
    val today = now.toLocalDate()
    val month = YearMonth.from(today).toString()
    val day = days.find { it.date == today.toString() }
    val holiday = holidays.find { it.date == today.toString() && it.enabled }
    val saturday = today.dayOfWeek == DayOfWeek.SATURDAY
    val storedRules = remember(day?.rules) { day?.let { org.json.JSONObject(it.rules) } }
    val datedSettings = remember(settings, today) { settings.withDatedSchedule(today) }
    fun rule(key: String, fallback: String) =
        if (storedRules != null) storedRules.optString(key, fallback) else datedSettings[key] ?: fallback
    val workdays = rule("workingDays", "1,2,3,4,5,6").split(",").map(String::trim)
    val off = (day?.isHoliday ?: (holiday != null)) || today.dayOfWeek.value.toString() !in workdays
    val start = rule(if (saturday) "saturdayStart" else "weekdayStart", "08:15")
    val end =
        rule(if (saturday) "saturdayEnd" else "weekdayEnd", if (saturday) "15:30" else "17:00")
    val middayCutoff = punchInCutoff(LocalTime.parse(rule("latestStart", "12:30")))
    val punchInBlockedReason = when {
        leaves.any { it.date == today.toString() && it.halfDays == 2 } -> "Full-day leave is recorded for today."
        !off && isAfterPunchInCutoff(now.toLocalTime(), middayCutoff) ->
            "Punch In closed at ${middayCutoff.format(clockFormat)}. Use History to make a correction."
        else -> null
    }
    val monthly = remember(days, month) { days.filter { it.date.startsWith(month) } }
    val recordedIn = day?.inAt != null
    val complete = day?.outAt != null
    var permission by remember(today) { mutableIntStateOf(0) }
    var extra by remember(today, day?.extraWork) { mutableStateOf(day?.extraWork.orEmpty()) }
    val usedPermissions = MonthlyUsage(
        oneHour = monthly.any { it.permissionMinutes == 60 },
        twoHours = monthly.any { it.permissionMinutes == 120 },
    )
    val savedShift = storedRules?.optString("punchShift")
    val chosenShift = savedShift == PunchShift.SECOND_SHIFT.name || savedShift == PunchShift.HALF_DAY.name
    val target = day?.let(::secondShiftReminderInstant)
    val scheduledSecondShift = target != null && storedRules?.optBoolean(SCHEDULED_SECOND_SHIFT) == true
    val regularEnd = LocalTime.parse(end)
    val beforeShiftEnd = now.toLocalTime() < regularEnd
    val available = when {
        scheduledSecondShift && !beforeShiftEnd ->
            AttendanceEngine.eligiblePermissions(now.toLocalTime(), requireNotNull(target).atZone(zone).toLocalTime(), usedPermissions)
        !chosenShift -> AttendanceEngine.eligiblePermissions(now.toLocalTime(), regularEnd, usedPermissions)
        else -> emptyList()
    }.map { it.minutes }
    var askShift by remember(today) { mutableStateOf(false) }
    val haptic = LocalHapticFeedback.current
    var accessiblePunch by remember(today) { mutableStateOf<Boolean?>(null) }
    val workMinutes = if (complete) day!!.workedMinutes
        else day?.inAt?.let { ((now.toInstant().toEpochMilli() - it) / 60000).toInt().coerceAtLeast(0) } ?: 0
    fun punch(isIn: Boolean, shift: PunchShift = PunchShift.REGULAR, prior: Day? = null) {
        if (!daysLoaded || busy || (if (isIn) recordedIn else prior == null && (!recordedIn || complete))) return
        if (isIn && punchInBlockedReason != null) return
        if (isIn && !off && shift == PunchShift.REGULAR && requiresShiftChoice(ZonedDateTime.now(zone).toLocalTime(), middayCutoff)) {
            askShift = true
            return
        }
        val choice = prior?.extraWork ?: extra.takeIf { off }.orEmpty()
        if (prior == null && off && choice.isEmpty()) {
            run("Choose OT or C-OFF for this day.") {}
            return
        }
        val permissionMinutes = permission.takeIf { prior == null && !off && it in available } ?: 0
        val timestamp = System.currentTimeMillis()
        val stamp = displayTime(timestamp, zone)
        run(if (isIn) "Punch In saved at $stamp" else "Punch Out saved at $stamp") {
            val fix = captureLocation(activity)?.let { Fix(it.latitude, it.longitude, it.accuracy, it.time, it.provider) }
            if (isIn) store.punchIn(fix, timestamp, choice, shift)
            else store.punchOut(permissionMinutes, choice, fix, timestamp, prior?.date)
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            Reminders.schedule(activity)
        }
    }

    if (askShift) AlertDialog(
        onDismissRequest = { askShift = false },
        title = { Text("Choose attendance for this punch") },
        text = {
            val fullDay = secondShiftFullDayTarget(now.toLocalTime()).format(clockFormat)
            Text("Second Shift earns a full day at $fullDay. Choose Half Day to record a half-day shift.")
        },
        confirmButton = { TextButton(onClick = { askShift = false; punch(true, PunchShift.SECOND_SHIFT) }) { Text("Second Shift") } },
        dismissButton = { TextButton(onClick = { askShift = false; punch(true, PunchShift.HALF_DAY) }) { Text("Half Day") } },
    )

    accessiblePunch?.let { isIn ->
        PunchConfirmationDialog(
            isPunchIn = isIn,
            onDismiss = { accessiblePunch = null },
            onConfirm = { accessiblePunch = null; punch(isIn) },
        )
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        BrandHeader {
            IconButton(onClick = openProfile, modifier = Modifier.semantics { contentDescription = "Open profile" }) {
                ProfileAvatar(profile, 32.dp)
            }
        }
        DashboardClock(zone, today, clockFormat, profile)
        Section("") {
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Today’s attendance", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                StatusPill(
                    if (complete) human(day!!.status) else if (recordedIn) "Punched in" else if (punchInBlockedReason != null) "Punch In unavailable" else "Not punched in",
                    when {
                        complete && day?.status == "ABSENT" -> PunchOutRed
                        complete && day?.status == "HALF_DAY" -> Orange
                        complete && day?.status == "EXTRA_WORK" -> Purple
                        complete -> Green
                        punchInBlockedReason != null && !recordedIn -> Orange
                        recordedIn -> Green
                        else -> Muted
                    },
                )
            }
            Text(holiday?.name ?: when {
                off -> "Weekly off"
                scheduledSecondShift -> "Second Shift"
                target != null -> "Second Shift · Full day at ${target.atZone(zone).format(clockFormat)}"
                savedShift == PunchShift.HALF_DAY.name -> "Half Day selected"
                else -> "Shift · ${LocalTime.parse(start).format(clockFormat)} – ${LocalTime.parse(end).format(clockFormat)}"
            }, color = Muted)
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val sideBySide = maxWidth >= 245.dp && LocalDensity.current.fontScale < 1.35f
                val punches: @Composable (Modifier) -> Unit = { cell ->
                    PunchMetric("Punch In", displayTime(day?.inAt, zone), Green, cell)
                    PunchMetric("Punch Out", displayTime(day?.outAt, zone), PunchOutRed, cell)
                }
                if (sideBySide) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { punches(Modifier.weight(1f)) }
                } else Column(verticalArrangement = Arrangement.spacedBy(6.dp)) { punches(Modifier.fillMaxWidth()) }
            }
            if (recordedIn) Detail(if (complete) "Worked" else "Working so far", duration(workMinutes))
            if (!complete) {
                val isPunchIn = !recordedIn
                val punchLabel = if (isPunchIn) "Punch In" else "Punch Out"
                val waitingForChoice = off && extra !in listOf("OT", "C-OFF")
                val blockedReason = punchInBlockedReason.takeIf { isPunchIn }
                val enabled = daysLoaded && !busy && !waitingForChoice && blockedReason == null
                val selectedPermission = permission.takeIf { it in available } ?: 0
                val adjustedTarget = target?.minusSeconds(selectedPermission * 60L)

                if (scheduledSecondShift) {
                    val halfDay = regularEnd.format(clockFormat)
                    val fullDay = requireNotNull(adjustedTarget).atZone(zone).format(clockFormat)
                    Text("Half Day from $halfDay · Full Day from $fullDay", color = Muted)
                }
                if (off) {
                    Text("Choose how to count this extra workday.", color = Muted)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("OT", "C-OFF").forEach { selection ->
                            FilterChip(extra == selection, { extra = selection }, { Text(selection) },
                                enabled = !busy)
                        }
                    }
                }
                if (recordedIn && !off && available.isNotEmpty()) {
                    Text("Early-departure permission", style = MaterialTheme.typography.titleSmall)
                    Row(
                        Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        (listOf(0) + available).forEach { minutes ->
                            FilterChip(selectedPermission == minutes, { permission = minutes }, {
                                Text(if (minutes == 0) "None" else "${minutes / 60}h")
                            }, enabled = !busy)
                        }
                    }
                }

                val summary = when {
                    !daysLoaded -> "Loading today’s attendance…"
                    busy -> "Saving the punch…"
                    blockedReason != null -> blockedReason
                    waitingForChoice -> "Choose OT or C-OFF to continue."
                    isPunchIn -> "Next: Punch In · Saves the current time."
                    scheduledSecondShift -> when {
                        beforeShiftEnd -> "Punching out now counts as absent."
                        now.toInstant() < requireNotNull(adjustedTarget) -> "Punching out now counts as a half-day."
                        else -> "Punching out now counts as a full day."
                    }
                    target != null && now.toInstant() < target ->
                        "Punching out before 8 hours 15 minutes of work counts as a half-day."
                    chosenShift -> "Next: Punch Out · Saves the current time."
                    !off && beforeShiftEnd && selectedPermission == 0 ->
                        "Early Punch Out without permission counts as a half-day."
                    !off && selectedPermission > 0 ->
                        "Punch Out with ${selectedPermission / 60}-hour early-departure permission."
                    else -> "Next: Punch Out · Saves the current time."
                }
                val warning = blockedReason != null ||
                    (recordedIn && adjustedTarget != null &&
                        (now.toInstant() < adjustedTarget || scheduledSecondShift && beforeShiftEnd)) ||
                    (!off && recordedIn && !chosenShift && beforeShiftEnd && selectedPermission == 0)
                Text(
                    summary,
                    modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }
                        .then(if (warning) Modifier.background(Orange.copy(alpha = .10f), RoundedCornerShape(12.dp))
                            .padding(10.dp) else Modifier),
                    color = if (warning) Orange else Muted,
                    style = MaterialTheme.typography.bodyMedium,
                )
                SwipePunchAction(
                    punchLabel,
                    if (isPunchIn) PunchSwipeKind.IN else PunchSwipeKind.OUT,
                    enabled,
                    saving = busy,
                    onAccessiblePunch = { accessiblePunch = isPunchIn },
                ) {
                    punch(isPunchIn)
                }
            }
        }
        val priorOpen = days.filter { it.date < today.toString() && it.inAt != null && it.outAt == null }
            .maxByOrNull { it.date }
        priorOpen?.let { entry ->
            Section("Missing Punch Out") {
                val arrival = entry.inAt ?: 0L
                val canPunchOut = now.toInstant().toEpochMilli() - arrival < Duration.ofHours(24).toMillis()
                Text(
                    if (canPunchOut) "You did not punch out on ${entry.date}. Punch out now or review it in History."
                    else "You did not punch out on ${entry.date}. Use History to correct it.",
                    color = Orange,
                )
                if (canPunchOut) {
                    PreviousPunchOutAction(date = entry.date, enabled = !busy) { punch(false, prior = entry) }
                }
                OutlinedButton(onClick = { openHistory(entry.date) }, modifier = Modifier.fillMaxWidth()) {
                    Text("Review in History")
                }
            }
        }
        if (day != null && leaves.any { it.date == day.date && day.hasLeaveConflict(it) }) {
            Section("Review overlapping leave") {
                Text("Your punch is saved. Review the overlapping leave before using your attendance totals.")
                TextButton(onClick = { openHistory(day.date) }) { Text("Review in History") }
            }
        }
        ReminderHealthNotice()
        HomeMonthlyCards(today, monthly, days, leaves, settings, clockFormat, recordedIn && !complete)
    }
}

private val homePolicyDefaults = AttendancePolicy()

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HomeMonthlyCards(
    today: LocalDate,
    monthly: List<Day>,
    days: List<Day>,
    leaves: List<Leave>,
    settings: Map<String, String>,
    clockFormat: DateTimeFormatter,
    inProgress: Boolean,
) {
    val firstLimit = settings["firstLimit"]?.toIntOrNull() ?: homePolicyDefaults.firstLimit
    val secondLimit = settings["secondLimit"]?.toIntOrNull() ?: homePolicyDefaults.secondLimit
    val totals = remember(today, monthly, firstLimit, secondLimit) {
        homeAttendanceTotals(monthly.filter { it.date <= today.toString() }, firstLimit, secondLimit)
    }
    val cl = remember(today, days, leaves, settings["annualCL"]) {
        val byDate = days.associateBy { it.date }
        val used = leaves.filter {
            it.date.startsWith(today.year.toString()) && it.date <= today.toString() && it.type == "CL" &&
                byDate[it.date]?.hasLeaveConflict(it) != true
        }
            .sumOf { it.halfDays } / 2.0
        (settings["annualCL"]?.toDoubleOrNull() ?: 15.0) - used
    }
    val coff = remember(today, days, leaves) {
        runCatching { compOffRemaining(today, days, leaves).toString().removeSuffix(".0") }
            .getOrNull()
    }
    val firstGrace = settings["firstGraceMinutes"]?.toIntOrNull() ?: homePolicyDefaults.firstGraceMinutes
    val secondGrace = settings["secondGraceMinutes"]?.toIntOrNull() ?: homePolicyDefaults.secondGraceMinutes
    val weekday = settings["weekdayStart"]?.let(LocalTime::parse) ?: homePolicyDefaults.start
    val saturday = settings["saturdayStart"]?.let(LocalTime::parse) ?: homePolicyDefaults.start
    fun deadline(grace: Int): String {
        val weekdayCutoff = weekday.plusMinutes(grace.toLong()).format(clockFormat)
        val saturdayCutoff = saturday.plusMinutes(grace.toLong()).format(clockFormat)
        return if (weekday == saturday) "Until $weekdayCutoff"
        else "Weekdays through $weekdayCutoff · Saturdays through $saturdayCutoff"
    }

    FlowRow(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text("This month", Modifier.align(Alignment.CenterVertically).semantics { heading() },
            style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Surface(
            Modifier.align(Alignment.CenterVertically),
            color = PaleBlue, shape = RoundedCornerShape(50),
        ) {
            Row(Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(Icons.Outlined.DateRange, contentDescription = null, Modifier.size(18.dp), tint = Blue)
                Text(today.format(DateTimeFormatter.ofPattern("MMMM yyyy", Locale.getDefault())),
                    color = Blue, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
            }
        }
    }

    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val stacked = maxWidth < 295.dp || LocalDensity.current.fontScale >= 1.45f
        val daysWorked: @Composable (Modifier) -> Unit = { modifier ->
            MonthlySummaryMetric("Days worked", totals.daysWorked.toString().removeSuffix(".0"), modifier,
                highlighted = true, inProgress = inProgress)
        }
        val overtime: @Composable (Modifier) -> Unit = { modifier ->
            MonthlySummaryMetric("Overtime", duration(totals.overtimeMinutes), modifier)
        }
        if (stacked) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                daysWorked(Modifier.fillMaxWidth())
                overtime(Modifier.fillMaxWidth())
            }
        } else {
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                daysWorked(Modifier.weight(1f).fillMaxHeight())
                overtime(Modifier.weight(1f).fillMaxHeight())
            }
        }
    }

    Section("") {
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Late allowances", Modifier.align(Alignment.CenterVertically).semantics { heading() },
                style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            StatusPill("${totals.firstAllowanceLeft + totals.secondAllowanceLeft} left", Orange)
        }
        MonthlyAllowanceRow(firstGrace, deadline(firstGrace), totals.firstAllowanceLeft, firstLimit)
        HorizontalDivider(color = Line)
        MonthlyAllowanceRow(secondGrace, deadline(secondGrace), totals.secondAllowanceLeft, secondLimit)
    }

    Section("Leave balances") {
        val casual = "${cl.toString().removeSuffix(".0")} days"
        val compensatory = coff?.let { "$it days" } ?: "Review"
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            if (maxWidth < 225.dp || LocalDensity.current.fontScale >= 1.45f) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    MonthlyLeaveBalance("CL", casual)
                    HorizontalDivider(color = Line)
                    MonthlyLeaveBalance("C-OFF", compensatory)
                }
            } else {
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                    horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    MonthlyLeaveBalance("CL", casual, Modifier.weight(1f))
                    VerticalDivider(Modifier.fillMaxHeight(), color = Line)
                    MonthlyLeaveBalance("C-OFF", compensatory, Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun MonthlySummaryMetric(
    label: String,
    value: String,
    modifier: Modifier,
    highlighted: Boolean = false,
    inProgress: Boolean = false,
) {
    Surface(modifier, shape = RoundedCornerShape(18.dp), border = BorderStroke(1.dp, Line),
        color = if (highlighted) PaleBlue else MaterialTheme.colorScheme.surface) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                if (highlighted) {
                    Icon(Icons.Outlined.DateRange, contentDescription = null, Modifier.size(22.dp), tint = Blue)
                } else {
                    val tint = Blue
                    Canvas(Modifier.size(22.dp)) {
                        val stroke = 1.7.dp.toPx()
                        drawCircle(tint, size.minDimension / 2 - stroke, style = Stroke(stroke))
                        drawLine(tint, center, Offset(center.x, size.height * .25f), stroke)
                        drawLine(tint, center, Offset(size.width * .69f, size.height * .61f), stroke)
                    }
                }
                Text(label, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            }
            Text(value, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.ExtraBold)
            if (inProgress) StatusPill("Today in progress", Blue)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MonthlyAllowanceRow(grace: Int, deadline: String, remaining: Int, limit: Int) {
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
        verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Column(Modifier.align(Alignment.CenterVertically)) {
            Text("$grace-minute allowance", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Text(deadline, style = MaterialTheme.typography.bodySmall, color = Muted)
        }
        StatusPill("$remaining of $limit left", if (remaining > 0) Green else Orange)
    }
}

@Composable
private fun MonthlyLeaveBalance(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = MaterialTheme.typography.labelLarge, color = Muted)
        Text(value, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.ExtraBold)
    }
}

@Composable
internal fun PreviousPunchOutAction(date: String, enabled: Boolean, onPunch: () -> Unit) {
    var confirming by remember(date) { mutableStateOf(false) }
    SwipePunchAction("Punch Out for $date", PunchSwipeKind.OUT, enabled,
        onAccessiblePunch = { confirming = true }, onPunch = onPunch)
    if (confirming && enabled) {
        PunchConfirmationDialog(
            isPunchIn = false,
            onDismiss = { confirming = false },
            onConfirm = { confirming = false; onPunch() },
            workDate = date,
        )
    }
}

@Composable
internal fun PunchConfirmationDialog(
    isPunchIn: Boolean, onDismiss: () -> Unit, onConfirm: () -> Unit, workDate: String? = null,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (isPunchIn) "Confirm Punch In" else "Confirm Punch Out") },
        text = { Text(workDate?.let { "This will record the current time as Punch Out for $it." }
            ?: "This will record the current time.") },
        confirmButton = { TextButton(onClick = onConfirm) { Text("Confirm") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun DashboardClock(zone: ZoneId, date: LocalDate, format: DateTimeFormatter, profile: Profile) {
    val now by produceState(ZonedDateTime.now(zone), zone) {
        while (true) {
            value = ZonedDateTime.now(zone)
            delay(1000)
        }
    }
    val profileBlock: @Composable (Modifier) -> Unit = { modifier ->
        Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            StatusPill(deviceGreeting(now.toInstant()), Blue)
            if (profile.name.isNotBlank()) Text(profile.name,
                style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            listOf(profile.company, profile.designation).map(String::trim).filter(String::isNotEmpty)
                .forEach { Text(it, style = MaterialTheme.typography.bodyMedium, color = Muted) }
        }
    }
    val clockBlock: @Composable (Modifier) -> Unit = { modifier ->
        Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(now.format(format), style = MaterialTheme.typography.displaySmall,
                fontWeight = FontWeight.ExtraBold, color = Blue)
            Text(date.format(DateTimeFormatter.ofPattern("EEEE, d MMMM yyyy", Locale.getDefault())), color = Muted)
        }
    }
    Section("") {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            if (maxWidth >= 285.dp && LocalDensity.current.fontScale < 1.25f) {
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    profileBlock(Modifier.weight(1f))
                    clockBlock(Modifier.weight(1f))
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    profileBlock(Modifier.fillMaxWidth())
                    HorizontalDivider(color = Line)
                    clockBlock(Modifier.fillMaxWidth())
                }
            }
        }
    }
}
