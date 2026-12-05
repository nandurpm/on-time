package dev.ontime.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.clickable
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.background
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DateRange
import androidx.compose.material.icons.outlined.Person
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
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

private data class HomeAnnouncement(
    val title: String,
    val message: String,
    val color: androidx.compose.ui.graphics.Color,
)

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
    val days by store.days.collectAsState(initial = emptyList())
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
    fun rule(key: String, fallback: String) =
        if (storedRules != null) storedRules.optString(key, fallback) else settings[key] ?: fallback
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
    var verifying by remember { mutableStateOf(false) }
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
    val prefs = DevicePrefs(activity)
    val haptic = LocalHapticFeedback.current
    var accessiblePunch by remember(today) { mutableStateOf<Boolean?>(null) }
    val workMinutes = if (complete) day!!.workedMinutes
        else day?.inAt?.let { ((now.toInstant().toEpochMilli() - it) / 60000).toInt().coerceAtLeast(0) } ?: 0
    val announcement = when {
        recordedIn && !complete -> HomeAnnouncement(
            title = "Punch-out reminder",
            message = "Remember to punch out before leaving.",
            color = Orange,
        )
        holiday != null -> HomeAnnouncement(
            title = "Holiday",
            message = holiday.name,
            color = Green,
        )
        punchInBlockedReason != null && !recordedIn -> HomeAnnouncement(
            title = "Punch-in unavailable",
            message = punchInBlockedReason,
            color = Orange,
        )
        else -> null
    }

    fun punch(isIn: Boolean, shift: PunchShift = PunchShift.REGULAR, prior: Day? = null) {
        if (busy || verifying || (if (isIn) recordedIn else prior == null && (!recordedIn || complete))) return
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
        verifying = true
        verifyPunch(activity, prefs.biometric) { allowed, note ->
            if (!allowed) run(note) {}
            else {
                val timestamp = System.currentTimeMillis()
                val stamp = displayTime(timestamp, zone)
                run(if (isIn) "Punch In saved at $stamp" else "Punch Out saved at $stamp") {
                    val fix = if (prefs.gps) captureLocation(activity)?.let {
                        Fix(it.latitude, it.longitude, it.accuracy, it.time)
                    } else null
                    if (isIn) store.punchIn(fix, timestamp, choice, shift)
                    else store.punchOut(permissionMinutes, choice, fix, timestamp, prior?.date)
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    Reminders.schedule(activity)
                }
            }
            verifying = false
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
            if (recordedIn) {
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    val sideBySide = maxWidth >= 255.dp && LocalDensity.current.fontScale < 1.35f
                    val punches: @Composable (Modifier) -> Unit = { cell ->
                        PunchMetric("Punch In", displayTime(day?.inAt, zone), Green, cell)
                        if (complete) PunchMetric("Punch Out", displayTime(day?.outAt, zone), PunchOutRed, cell)
                        PunchMetric("Working time", duration(workMinutes), Blue, cell)
                    }
                    if (sideBySide && !complete) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { punches(Modifier.weight(1f)) }
                    } else Column(verticalArrangement = Arrangement.spacedBy(6.dp)) { punches(Modifier.fillMaxWidth()) }
                }
            }
            if (!complete) {
                val isPunchIn = !recordedIn
                val punchLabel = if (isPunchIn) "Punch In" else "Punch Out"
                val waitingForChoice = off && extra !in listOf("OT", "C-OFF")
                val blockedReason = punchInBlockedReason.takeIf { isPunchIn }
                val enabled = !busy && !verifying && !waitingForChoice && blockedReason == null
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
                                enabled = !busy && !verifying)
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
                            }, enabled = !busy && !verifying)
                        }
                    }
                }

                val summary = when {
                    verifying -> "Waiting for punch verification…"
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
                if (verifying) LinearProgressIndicator(Modifier.fillMaxWidth())
                SwipePunchAction(
                    punchLabel,
                    if (isPunchIn) PunchSwipeKind.IN else PunchSwipeKind.OUT,
                    enabled,
                    saving = busy && !verifying,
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
                Text(entry.date, color = Muted)
                val arrival = entry.inAt ?: 0L
                if (now.toInstant().toEpochMilli() - arrival < Duration.ofHours(24).toMillis()) {
                    SwipePunchAction("Punch Out for ${entry.date}", PunchSwipeKind.OUT, !busy && !verifying,
                        onAccessiblePunch = { openHistory(entry.date) }) { punch(false, prior = entry) }
                }
                TextButton(onClick = { openHistory(entry.date) }) { Text("Review in History") }
            }
        }
        ReminderHealthNotice()
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("This month", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Text(today.format(DateTimeFormatter.ofPattern("MMMM yyyy", Locale.getDefault())),
                style = MaterialTheme.typography.labelLarge, color = Blue)
        }
        HomeMonthlyCards(today, monthly, days, leaves, settings, clockFormat, recordedIn && !complete)
        announcement?.let { HomeAnnouncementCard(it) }
        HomeQuickActions(
            today = today,
            openHistory = openHistory,
            openProfile = openProfile,
        )
    }
}

private val homePolicyDefaults = AttendancePolicy()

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
    val cl = remember(today.year, leaves, settings["annualCL"]) {
        val used = leaves.filter { it.date.startsWith(today.year.toString()) && it.type == "CL" }
            .sumOf { it.halfDays } / 2.0
        (settings["annualCL"]?.toDoubleOrNull() ?: 15.0) - used
    }
    val coff = remember(today, days, leaves) {
        runCatching { compOffRemaining(today, days, leaves).toString().removeSuffix(".0") }
            .getOrNull()
    }
    var showAllowances by rememberSaveable { mutableStateOf(false) }

    if (showAllowances) {
        val weekday = settings["weekdayStart"]?.let(LocalTime::parse) ?: homePolicyDefaults.start
        val saturday = settings["saturdayStart"]?.let(LocalTime::parse) ?: homePolicyDefaults.start
        fun deadline(grace: Int): String {
            val weekdayCutoff = weekday.plusMinutes(grace.toLong()).format(clockFormat)
            val saturdayCutoff = saturday.plusMinutes(grace.toLong()).format(clockFormat)
            return if (weekday == saturday) "Through $weekdayCutoff"
            else "Weekdays through $weekdayCutoff · Saturdays through $saturdayCutoff"
        }

        AlertDialog(
            onDismissRequest = { showAllowances = false },
            title = { Text("Late allowances") },
            text = {
                Column(
                    Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text("First window · ${totals.firstAllowanceLeft} of $firstLimit left")
                    Text(deadline(settings["firstGraceMinutes"]?.toIntOrNull() ?: homePolicyDefaults.firstGraceMinutes))
                    Text("Second window · ${totals.secondAllowanceLeft} of $secondLimit left")
                    Text(deadline(settings["secondGraceMinutes"]?.toIntOrNull() ?: homePolicyDefaults.secondGraceMinutes))
                }
            },
            confirmButton = { TextButton(onClick = { showAllowances = false }) { Text("Done") } },
        )
    }

    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val columns = if (LocalDensity.current.fontScale >= 1.45f || maxWidth < 295.dp) 1 else 2
        val cards: List<@Composable (Modifier) -> Unit> = listOf(
            { modifier ->
                MetricTile("Days worked", totals.daysWorked.toString().removeSuffix(".0"), Blue, modifier,
                    detail = "Today in progress".takeIf { inProgress })
            },
            { modifier ->
                MetricTile("Late allowances", "${totals.firstAllowanceLeft + totals.secondAllowanceLeft} left", Orange,
                    modifier.clip(RoundedCornerShape(16.dp)).clickable(
                        role = Role.Button,
                        onClickLabel = "View allowance breakdown",
                        onClick = { showAllowances = true },
                    ), detail = "View breakdown")
            },
            { modifier ->
                MetricTile("Leave balances", "CL ${cl.toString().removeSuffix(".0")} days", Green, modifier,
                    detail = coff?.let { "C-OFF $it days" } ?: "C-OFF: Review")
            },
            { modifier ->
                MetricTile("Overtime", duration(totals.overtimeMinutes), Blue, modifier)
            },
        )
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            cards.chunked(columns).forEach { row ->
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { card -> card(Modifier.weight(1f).fillMaxHeight().heightIn(min = 108.dp)) }
                }
            }
        }
    }
}

@Composable
internal fun PunchConfirmationDialog(isPunchIn: Boolean, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (isPunchIn) "Confirm Punch In" else "Confirm Punch Out") },
        text = { Text("This will record the current time.") },
        confirmButton = { TextButton(onClick = onConfirm) { Text("Confirm") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun HomeAnnouncementCard(announcement: HomeAnnouncement) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = announcement.color.copy(alpha = 0.10f),
        ),
        border = BorderStroke(1.dp, announcement.color.copy(alpha = 0.25f)),
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Box(
                modifier = Modifier
                    .padding(top = 6.dp)
                    .size(10.dp)
                    .background(announcement.color, RoundedCornerShape(50)),
            )
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    announcement.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    announcement.message,
                    color = Muted,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
    }
}

@Composable
private fun HomeQuickActions(
    today: LocalDate,
    openHistory: (String) -> Unit,
    openProfile: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            "Quick actions",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            HomeQuickAction(
                label = "History",
                icon = Icons.Outlined.DateRange,
                tint = Blue,
                onClick = { openHistory(today.toString()) },
                modifier = Modifier.weight(1f),
                contentDescription = "Open today's attendance history",
            )
            HomeQuickAction(
                label = "Profile",
                icon = Icons.Outlined.Person,
                tint = Purple,
                onClick = openProfile,
                modifier = Modifier.weight(1f),
                contentDescription = "Open profile",
            )
        }
    }
}

@Composable
private fun HomeQuickAction(
    label: String,
    icon: ImageVector,
    tint: Color,
    onClick: () -> Unit,
    contentDescription: String,
    modifier: Modifier = Modifier,
) {
    Card(
        onClick = onClick,
        modifier = modifier.heightIn(min = 92.dp),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface,
        ),
        border = BorderStroke(
            1.dp,
            tint.copy(alpha = 0.22f),
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 10.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .background(tint.copy(alpha = 0.13f), RoundedCornerShape(12.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, contentDescription = contentDescription, tint = tint, modifier = Modifier.size(22.dp))
            }
            Spacer(Modifier.height(7.dp))
            Text(
                label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
            )
        }
    }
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
            val job = listOf(profile.company, profile.designation).filter(String::isNotBlank)
            if (job.isNotEmpty()) Text(job.joinToString(" · "), color = Muted)
        }
    }
    val clockBlock: @Composable (Modifier) -> Unit = { modifier ->
        Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(now.format(format), style = MaterialTheme.typography.displaySmall,
                fontWeight = FontWeight.ExtraBold, color = Blue)
            Text(date.format(DateTimeFormatter.ofPattern("EEEE, d MMMM yyyy", Locale.getDefault())), color = Muted)
            StatusPill("Live time", Green)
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
