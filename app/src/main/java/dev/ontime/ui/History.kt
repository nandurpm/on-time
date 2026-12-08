package dev.ontime.ui

import dev.ontime.domain.PunchShift
import dev.ontime.domain.punchInCutoff
import dev.ontime.domain.requiresShiftChoice
import dev.ontime.domain.withDatedSchedule
import android.app.TimePickerDialog
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.KeyboardArrowRight
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.ontime.data.*
import java.time.*
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.delay
import org.json.JSONObject

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun History(store: Store, settings: Map<String, String>, zone: ZoneId, run: RunAction, initialDate: String? = null, isCurrent: Boolean = true, onDateOpened: () -> Unit = {}) {
    val context = LocalContext.current
    val clockFormat = clockFormatFor(context)
    val installedOn = remember(context, zone) {
        val installedAt = context.packageManager.getPackageInfo(context.packageName, 0).firstInstallTime
        Instant.ofEpochMilli(installedAt).atZone(zone).toLocalDate()
    }
    fun displayTime(epoch: Long?, workZone: ZoneId) = formatPunchTime(epoch, workZone, clockFormat)
    val currentTime by produceState(Instant.now()) {
        while (true) {
            value = Instant.now()
            delay(30_000)
        }
    }
    val today = currentTime.atZone(zone).toLocalDate()
    val all by store.days.collectAsState(initial = emptyList())
    val holidays by store.holidays.collectAsState(initial = emptyList())
    val leaves by store.leave.collectAsState(initial = emptyList())
    var monthText by rememberSaveable { mutableStateOf(YearMonth.from(today).toString()) }
    val month = YearMonth.parse(monthText)
    var selected by rememberSaveable { mutableStateOf(today.toString()) }
    var entryDetails by rememberSaveable { mutableStateOf(false) }
    var calendar by rememberSaveable { mutableStateOf(true) }
    androidx.activity.compose.BackHandler(isCurrent && entryDetails) { entryDetails = false }
    LaunchedEffect(initialDate) {
        initialDate?.let { date ->
            monthText = YearMonth.from(LocalDate.parse(date)).toString()
            selected = date
            entryDetails = !calendar
            onDateOpened()
        }
    }
    var filter by rememberSaveable { mutableStateOf("All") }
    var dialog by remember { mutableStateOf("") }
    val byDate = remember(all) { all.associateBy { it.date } }
    val holidayMap = remember(holidays) { holidays.filter { it.enabled }.associateBy { it.date } }
    val leaveMap = remember(leaves) { leaves.groupBy { it.date } }
    fun workdays(date: LocalDate) = (settings.withDatedSchedule(date)["workingDays"] ?: "1,2,3,4,5,6").split(",").map(String::trim)
    val dates = (1..month.lengthOfMonth()).map { month.atDay(it) }
    val trackingStart = remember(installedOn, all, leaves) {
        attendanceTrackingStart(installedOn, all, leaves).toString()
    }
    fun isAbsent(date: LocalDate): Boolean {
        val key = date.toString()
        if (byDate[key]?.status == "ABSENT") return true
        return date < today && key >= trackingStart && key !in byDate && key !in leaveMap && key !in holidayMap &&
            date.dayOfWeek.value.toString() in workdays(date)
    }
    fun label(date: LocalDate): String {
        val key = date.toString()
        val record = byDate[key]
        return when {
            record?.inAt != null && record.outAt == null && date < today -> "Missing Punch Out"
            record != null -> human(record.status)
            !leaveMap[key].isNullOrEmpty() -> leaveMap[key].orEmpty().joinToString { it.type }
            key in holidayMap -> holidayMap.getValue(key).name
            date.dayOfWeek.value.toString() !in workdays(date) -> "Weekly off"
            isAbsent(date) -> "Absent"
            else -> "No entry"
        }
    }
    val blue = Blue
    val orange = Orange
    val green = Green
    val rose = Rose
    val purple = Purple
    val selectedText = MaterialTheme.colorScheme.onPrimary
    fun tint(date: LocalDate): Color? {
        val key = date.toString()
        val day = byDate[key]
        return when {
            day?.status == "ABSENT" -> rose
            day?.status == "HALF_DAY" -> orange
            day?.late == true -> orange
            day?.inAt != null -> green
            key in holidayMap -> rose
            !leaveMap[key].isNullOrEmpty() -> blue
            date.dayOfWeek.value.toString() !in workdays(date) -> purple
            else -> null
        }
    }
    val filtered =
        dates.reversed().filter { date ->
            val key = date.toString()
            val d = byDate[key]
            when (filter) {
                "Present" ->
                    d?.status?.contains("FULL", true) == true ||
                        d?.status?.contains("PRESENT", true) == true
                "Late" -> d?.late == true
                "Half-day" -> d?.status?.contains("HALF", true) == true
                "Leave" -> key in leaveMap
                "Holiday" -> key in holidayMap
                "Weekly off" -> date.dayOfWeek.value.toString() !in workdays(date) && key !in holidayMap
                "C-OFF" ->
                    d?.extraWork == "C-OFF" || leaveMap[key].orEmpty().any { it.type == "C-OFF" }
                "Absent" -> isAbsent(date)
                "Missing punch" -> d?.inAt != null && d.outAt == null && date < today
                else ->
                    isAbsent(date) || d != null ||
                        key in holidayMap ||
                        key in leaveMap ||
                        date.dayOfWeek.value.toString() !in workdays(date)
            }
        }
    val chosen = LocalDate.parse(selected)
    val corrections by store.corrections.collectAsState(initial = emptyList())
    val quotaMonth = CorrectionQuota.monthAt(currentTime.toEpochMilli())
    val correctionsRemaining = CorrectionQuota.remaining(
        corrections.count { CorrectionQuota.monthAt(it.at) == quotaMonth },
    )
    val quotaLabel = "$correctionsRemaining of ${CorrectionQuota.limit} remaining"
    val quotaMonthName = quotaMonth.format(DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ENGLISH))
    val rec = byDate[selected]
    val recordedZone = rec?.let { ZoneId.of(it.zone) } ?: zone
    val recordedLeave = leaveMap[selected].orEmpty()
    if (dialog == "cancelLeave") {
        AlertDialog(
            onDismissRequest = { dialog = "" },
            title = { Text("Cancel recorded leave?") },
            text = { Text("The leave balance will be recalculated. The recorded punches will stay in History.") },
            confirmButton = {
                TextButton(onClick = {
                    val date = selected
                    dialog = ""
                    run("Leave entry cancelled") { store.cancelLeave(date) }
                }) { Text("Cancel leave") }
            },
            dismissButton = { TextButton(onClick = { dialog = "" }) { Text("Keep leave") } },
        )
    }
    val halfDayWorked = rec?.status == "HALF_DAY"
    val selectedWorkdays = rec?.let {
        JSONObject(it.rules).optString("workingDays", "1,2,3,4,5,6").split(",").map(String::trim)
    } ?: workdays(chosen)
    val workdayForLeave = !(rec?.isHoliday ?: (selected in holidayMap)) &&
        chosen.dayOfWeek.value.toString() in selectedWorkdays
    val canRecordLeave = workdayForLeave && recordedLeave.isEmpty() && (rec == null || halfDayWorked)
    val canApplyCompOff = remember(chosen, all, leaves, canRecordLeave, halfDayWorked) {
        halfDayWorked && canRecordLeave &&
            runCatching { compOffRemaining(chosen, all, leaves) >= 0.5 }.getOrDefault(false)
    }
    val shiftEnd = remember(rec, chosen) {
        if (rec == null) null else runCatching {
            val secondTarget = dev.ontime.device.secondShiftReminderInstant(rec)
            if (secondTarget != null) return@runCatching secondTarget.atZone(recordedZone).toLocalTime()
            val saturday = chosen.dayOfWeek == DayOfWeek.SATURDAY
            val key = if (saturday) "saturdayEnd" else "weekdayEnd"
            val fallback = if (saturday) "15:30" else "17:00"
            LocalTime.parse(JSONObject(rec.rules).optString(key, fallback))
        }.getOrNull()
    }
    fun navigate(delta: Long) {
        val next = month.plusMonths(delta)
        monthText = next.toString()
        selected = next.atDay(1).toString()
    }
    val calendarState = rememberLazyListState()
    val entriesState = rememberLazyListState()
    val detailState = rememberLazyListState()
    LaunchedEffect(entryDetails, selected) {
        if (entryDetails) detailState.scrollToItem(0)
    }
    LazyColumn(
        state = if (entryDetails) detailState else if (calendar) calendarState else entriesState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                BrandHeader()
                ScreenHeading("History", if (entryDetails) "Entry details" else "Track your working days")
                val monthRows = dates.mapNotNull { byDate[it.toString()] }
                if (!entryDetails) {
                    AttendanceBreakdownPanel(monthRows, today, leaveDays = dates.count { it.toString() in leaveMap })
                }
                if (entryDetails) TextButton(onClick = { entryDetails = false }) { Text("Back to entries") }
                else {
                    TwoChoices("Calendar", "Entries", calendar) { calendar = it }
                    PeriodControl(month.format(DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ENGLISH)),
                        previous = { navigate(-1) }, next = { navigate(1) })
                }
            }
        }
        if (calendar && !entryDetails) item {
            Section("") {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                    TextButton(
                        onClick = {
                            monthText = YearMonth.from(today).toString()
                            selected = today.toString()
                        }
                    ) {
                        Text("Today")
                    }
                }
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    val scrollDates = maxWidth < 336.dp
                    val gridWidth = maxWidth.coerceAtLeast(336.dp)
                    if (scrollDates) Text(
                        "Swipe sideways to see all dates.",
                        Modifier.padding(horizontal = 4.dp),
                        color = Muted,
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Column((if (scrollDates) Modifier.horizontalScroll(rememberScrollState()) else Modifier)
                        .width(gridWidth)) {
                Row {
                    listOf("M", "T", "W", "T", "F", "S", "S").forEach {
                        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                            Text(it, color = Muted)
                        }
                    }
                }
                val dateNavigation by rememberUpdatedState<(Long) -> Unit> { navigate(it) }
                Column(if (scrollDates) Modifier else Modifier.pointerInput(Unit) {
                    var drag = 0f
                    detectHorizontalDragGestures(
                        onDragStart = { drag = 0f },
                        onDragEnd = {
                            if (drag < -48.dp.toPx()) dateNavigation(1)
                            if (drag > 48.dp.toPx()) dateNavigation(-1)
                        },
                    ) { _, amount -> drag += amount }
                }) {
                val offset = month.atDay(1).dayOfWeek.value - 1
                for (week in 0 until (offset + dates.size + 6) / 7) Row {
                    for (i in 0..6) {
                        val date = dates.getOrNull(week * 7 + i - offset)
                        Box(
                            Modifier.weight(1f)
                                .heightIn(min = 48.dp)
                                .background(
                                    if (date == chosen) Blue else date?.let { tint(it)?.copy(alpha = .13f) } ?: Color.Transparent,
                                    RoundedCornerShape(12.dp),
                                )
                                .clickable(
                                    enabled = date != null,
                                    role = Role.Button,
                                    onClick = { selected = date.toString() },
                                )
                                .then(if (date == null) Modifier else Modifier.semantics {
                                    contentDescription = date.format(DateTimeFormatter.ofPattern("EEEE, d MMMM", Locale.ENGLISH)) +
                                        ", " + label(date) + (if (date == today) ", today" else "") + if (date == chosen) ", selected" else ""
                                }),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (date != null)
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(
                                        date.dayOfMonth.toString(),
                                        style = if (date == today) MaterialTheme.typography.titleSmall.copy(textDecoration = androidx.compose.ui.text.style.TextDecoration.Underline) else MaterialTheme.typography.bodyMedium,
                                        color = if (date == chosen) selectedText else Ink,
                                    )
                                    if (
                                        date.toString() in byDate ||
                                            date.toString() in holidayMap ||
                                            date.toString() in leaveMap
                                    )
                                        Box(
                                            Modifier.size(4.dp)
                                                .background(
                                                    if (date == chosen) selectedText else Blue,
                                                    RoundedCornerShape(2.dp),
                                                )
                                        )
                                }
                        }
                    }
                }
                }
                    }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    StatusPill("Present", Green)
                    StatusPill("Late / half-day", Orange)
                    StatusPill("Weekly off", Purple)
                    StatusPill("Holiday", Rose)
                }
            }
        }

        if (calendar || entryDetails) item {
            Section(chosen.format(DateTimeFormatter.ofPattern("EEE, d MMM", Locale.ENGLISH))) {
                StatusPill(label(chosen), tint(chosen) ?: Blue)
                val departureDate = rec?.outAt?.let { Instant.ofEpochMilli(it).atZone(recordedZone).toLocalDate() }
                val outLabel = if (departureDate != null && departureDate > chosen) "Punch Out · next day" else "Punch Out"
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    val times: @Composable (Modifier) -> Unit = { cell ->
                        PunchMetric("Punch In", displayTime(rec?.inAt, recordedZone), Green, cell)
                        PunchMetric(outLabel, displayTime(rec?.outAt, recordedZone), PunchOutRed, cell)
                    }
                    if (maxWidth >= 245.dp && LocalDensity.current.fontScale < 1.35f) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { times(Modifier.weight(1f)) }
                    } else Column(verticalArrangement = Arrangement.spacedBy(6.dp)) { times(Modifier.fillMaxWidth()) }
                }
                rec?.let {
                    val rules = JSONObject(it.rules)
                    val punchShift = rules.optString("punchShift")
                    if (punchShift == "SECOND_SHIFT") Detail("Shift", "Second Shift")
                    else if (punchShift == "HALF_DAY") Detail("Shift", "Half Day selected")
                    Detail("Working duration", duration(it.workedMinutes))
                    val actualOut = it.outAt?.takeIf { departureDate == chosen }?.let { stamp ->
                        Instant.ofEpochMilli(stamp).atZone(recordedZone).toLocalTime()
                    }
                    if (actualOut != null && it.secondShift && shiftEnd != null) {
                        Detail("Full-day target", shiftEnd.format(clockFormat))
                    }
                    if (it.status == "HALF_DAY") {
                        val explanation = when {
                            punchShift == "HALF_DAY" -> "Half Day was selected at Punch In."
                            rules.optBoolean(dev.ontime.domain.SCHEDULED_SECOND_SHIFT) ->
                                "Punched out before the scheduled Second Shift full-day target."
                            punchShift == "SECOND_SHIFT" -> "Second Shift needs 8 hours 15 minutes of work."
                            actualOut != null && shiftEnd != null && actualOut < shiftEnd && it.permissionMinutes == 0 ->
                                "Punched out before the shift ended without early-departure permission."
                            it.late && it.allowance == 0 -> "Arrived late without a late-arrival allowance."
                            else -> "The saved punches did not meet this day’s full-day rule."
                        }
                        Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = MaterialTheme.shapes.small) {
                            Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text("Why this is a half-day", style = MaterialTheme.typography.titleSmall)
                                Text(explanation, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                    if (it.status != "EXTRA_WORK" && actualOut != null && shiftEnd != null && actualOut < shiftEnd) {
                        val minutes = (Duration.between(actualOut, shiftEnd).seconds + 59) / 60
                        Detail("Early departure", "${minutes} min before ${shiftEnd.format(clockFormat)}")
                    }
                    val unapplied = JSONObject(it.rules).optInt("unappliedPermissionMinutes")
                    if (unapplied > 0) {
                        Detail("Permission unavailable", "${unapplied / 60}h requested")
                    }
                    if (it.permissionMinutes > 0) {
                        Detail("Early-departure permission", if (it.permissionMinutes == 60) "1 hour" else "${it.permissionMinutes / 60} hours")
                    }
                    if (halfDayWorked && recordedLeave.any { leave -> leave.type == "C-OFF" && leave.halfDays == 1 }) {
                        Text("Half-day worked + half-day C-OFF", color = Muted,
                            style = MaterialTheme.typography.bodySmall)
                    }
                    if (it.late) Detail("Arrival", "Late")
                    if (it.otMinutes > 0) Detail("Overtime", duration(it.otMinutes))
                }
                corrections
                    .filter { it.date == selected }
                    .forEach {
                        Text("Correction · ${it.reason}", color = Muted)
                        Detail(
                            "Original",
                            displayTime(it.originalIn, recordedZone) +
                                " – " +
                                displayTime(it.originalOut, recordedZone),
                        )
                        Detail(
                            "Corrected",
                            displayTime(it.correctedIn, recordedZone) +
                                " – " +
                                displayTime(it.correctedOut, recordedZone),
                        )
                    }
                holidayMap[selected]?.let { Text(it.greeting, color = Muted) }
                recordedLeave.forEach { entry ->
                    Detail(entry.type, dayCount(entry.halfDays / 2.0))
                    if (entry.type == "C-OFF" && chosen in compOffBalance(chosen, all, leaves).unfundedDates) {
                        Text("C-OFF credit is unavailable for this date. Review the earning punches or cancel the leave.", color = Orange)
                    }
                    if (rec?.hasLeaveConflict(entry) == true) {
                        Text("Leave overlaps attendance. Review the punches or cancel the leave entry.", color = Orange)
                    }
                    TextButton(onClick = { dialog = "cancelLeave" }) { Text("Cancel leave entry") }
                }
                Detail("Corrections · $quotaMonthName", quotaLabel)
                if (correctionsRemaining == 0) {
                    Text("Monthly quota exhausted. Resets on the first day of the month (India time).",
                        style = MaterialTheme.typography.bodySmall, color = Muted)
                }
                Row {
                    TextButton(onClick = { dialog = "correct" }, enabled = chosen <= today && correctionsRemaining > 0) {
                        Text("Correct punches")
                    }
                    TextButton(onClick = { dialog = "leave" }, enabled = canRecordLeave) { Text("Record leave") }
                }
                if (canApplyCompOff) {
                    OutlinedButton(
                        onClick = { dialog = "coff" },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("Apply half-day C-OFF") }
                } else if (halfDayWorked && canRecordLeave) {
                    Text("No half-day C-OFF balance available for this date.",
                        style = MaterialTheme.typography.bodySmall, color = Muted)
                }
            }
        }
        if (!calendar && !entryDetails) {
        val upcoming = filtered.filter { date ->
            date > today && date.toString() !in byDate && date.toString() !in leaveMap
        }
        val entries = filtered - upcoming.toSet()
        item {
            Row(
                Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                listOf(
                        "All",
                        "Present",
                        "Late",
                        "Half-day",
                        "Leave",
                        "Holiday",
                        "Weekly off",
                        "C-OFF",
                        "Missing punch",
                        "Absent",
                    )
                    .forEach {
                        FilterChip(
                            selected = it == filter,
                            onClick = { filter = it },
                            label = { Text(it) },
                        )
                    }
            }
        }
        if (entries.isEmpty()) item {
            Section("") {
                Text(
                    if (filter == "All") "No attendance entries this month."
                    else "No \"$filter\" entries this month.",
                    color = Muted,
                )
                if (filter != "All") OutlinedButton(onClick = { filter = "All" }) { Text("Show all entries") }
            }
        }
        items(entries, key = { it.toString() }) { date ->
            Surface(
                onClick = { selected = date.toString(); entryDetails = true },
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Surface(color = PaleBlue, shape = RoundedCornerShape(14.dp), modifier = Modifier.width(64.dp)) {
                        Column(Modifier.padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(date.dayOfMonth.toString().padStart(2, '0'), style = MaterialTheme.typography.titleLarge,
                                color = Ink, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
                            Text(date.format(DateTimeFormatter.ofPattern("EEE", Locale.ENGLISH)).uppercase(),
                                style = MaterialTheme.typography.labelSmall, color = Muted)
                        }
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                            verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            StatusPill(label(date), tint(date) ?: Blue)
                            val record = byDate[date.toString()]
                            Text(
                                when {
                                    record?.outAt != null -> duration(record.workedMinutes)
                                    record?.inAt != null && date < today -> "No Punch Out"
                                    record?.inAt != null -> "In progress"
                                    date > today -> "Upcoming"
                                    date == today -> "Today"
                                    else -> "No punches"
                                }, color = Muted, style = MaterialTheme.typography.labelMedium,
                            )
                        }
                    val record = byDate[date.toString()]
                    if (record?.inAt != null) {
                        val savedZone = ZoneId.of(record.zone)
                        Text("In ${displayTime(record.inAt, savedZone)}  ·  Out ${displayTime(record.outAt, savedZone)}",
                            color = Ink, style = MaterialTheme.typography.bodyMedium)
                        if (record.late) Text("Late arrival", color = Orange, style = MaterialTheme.typography.bodySmall)
                        if (corrections.any { it.date == record.date }) Text("Corrected", color = Muted, style = MaterialTheme.typography.bodySmall)
                    }
                    }
                    Icon(Icons.Outlined.KeyboardArrowRight, contentDescription = "Open attendance details", tint = Muted)
                }
            }
        }
        if (upcoming.isNotEmpty()) {
            item {
                Text("Upcoming holidays and weekly offs", modifier = Modifier.semantics { heading() },
                    style = MaterialTheme.typography.titleMedium, color = Ink,
                    fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
            }
            items(upcoming.asReversed(), key = { it.toString() }) { date ->
                Surface(onClick = { selected = date.toString(); entryDetails = true },
                    shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                    Box(Modifier.padding(14.dp)) {
                        Detail(date.format(DateTimeFormatter.ofPattern("EEE, d MMM", Locale.ENGLISH)), label(date))
                    }
                }
            }
        }
        }
    }
    if (dialog == "correct") {
        val recordZone = recordedZone
        val context = LocalContext.current
        val saturday = chosen.dayOfWeek == DayOfWeek.SATURDAY
        val defaults = dev.ontime.domain.AttendancePolicy()
        val savedRules = rec?.let { JSONObject(it.rules) }
        fun shiftTime(key: String, default: LocalTime): LocalTime {
            val value = if (savedRules != null) savedRules.optString(key, default.toString()) else settings.withDatedSchedule(chosen)[key]
            return value?.let { runCatching { LocalTime.parse(it) }.getOrNull() } ?: default
        }
        val arrivalDefault = shiftTime(if (saturday) "saturdayStart" else "weekdayStart", defaults.start)
        val departureDefault = shiftEnd ?: shiftTime(if (saturday) "saturdayEnd" else "weekdayEnd", defaults.end(chosen))
        val baseline = remember(selected) { rec }
        var arrival by remember(selected) { mutableStateOf(baseline?.inAt) }
        var end by remember(selected) { mutableStateOf(baseline?.outAt) }
        val offDay = !workdayForLeave
        var extraWork by remember(selected) { mutableStateOf(rec?.extraWork.orEmpty()) }
        val savedShift = savedRules?.optString("punchShift")?.let { name ->
            PunchShift.entries.firstOrNull { it.name == name }
        }
        var correctedShift by remember(selected) { mutableStateOf(savedShift?.takeUnless { it == PunchShift.REGULAR }) }
        val cutoff = punchInCutoff(shiftTime("latestStart", defaults.latestStart))
        val needsShift = !offDay && arrival != baseline?.inAt && arrival?.let {
            requiresShiftChoice(Instant.ofEpochMilli(it).atZone(recordZone).toLocalTime(), cutoff)
        } == true
        var nextDay by remember(selected) { mutableStateOf(rec?.outAt?.let {
            Instant.ofEpochMilli(it).atZone(recordZone).toLocalDate() > chosen
        } ?: false) }
        var reason by remember(selected) { mutableStateOf("") }
        var validationRequested by remember(selected) { mutableStateOf(false) }
        var selectionError by remember(selected) { mutableStateOf("") }
        fun chooseTime(current: Long?, original: Long?, fallback: LocalTime, date: LocalDate = chosen, onTimeSelected: (Long) -> Unit) {
            val initial = current?.let { Instant.ofEpochMilli(it).atZone(recordZone).toLocalTime() }
                ?: fallback
            TimePickerDialog(context, { _, hour, minute ->
                val replacement = correctionMinute(original, date.atTime(hour, minute), recordZone)
                if (replacement == null) {
                    selectionError = "This time is skipped by a clock change. Choose another time."
                } else {
                    selectionError = ""
                    onTimeSelected(replacement)
                }
            }, initial.hour, initial.minute, android.text.format.DateFormat.is24HourFormat(context)).show()
        }
        val now = System.currentTimeMillis()
        val inTime = arrival
        val outTime = end
        val error = when {
            correctionsRemaining == 0 -> "Monthly correction limit reached."
            rec?.inAt != baseline?.inAt || rec?.outAt != baseline?.outAt ||
                rec?.extraWork != baseline?.extraWork || rec?.zone != baseline?.zone ->
                "This attendance record changed. Close and reopen the correction."
            selectionError.isNotBlank() -> selectionError
            inTime == null && validationRequested -> "Choose a Punch In time."
            inTime == null -> ""
            inTime > now || (outTime != null && outTime > now) -> "Punch times cannot be in the future."
            outTime != null && outTime <= inTime -> "Punch Out must be after Punch In."
            rec != null && rec.inAt == inTime && rec.outAt == outTime && rec.extraWork == extraWork && validationRequested -> "Change a punch time or classification."
            offDay && extraWork.isEmpty() -> "Choose OT or C-OFF."
            needsShift && correctedShift == null -> "Choose Half Day or Second Shift."
            reason.trim().length > 2000 -> "Use 2000 characters or fewer for the reason."
            reason.isBlank() && validationRequested -> "Enter a reason for the correction."
            else -> ""
        }
        AlertDialog(
            onDismissRequest = { dialog = "" },
            title = { Text("Correct $selected") },
            text = {
                Column(
                    Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text("$quotaLabel in $quotaMonthName (India time)", style = MaterialTheme.typography.bodySmall)
                    OutlinedButton(onClick = { chooseTime(arrival, baseline?.inAt, arrivalDefault) { arrival = it } }, modifier = Modifier.fillMaxWidth()) {
                        Text("Punch In: ${arrival?.let { displayTime(it, recordZone) } ?: "Choose time"}")
                    }
                    OutlinedButton(onClick = { chooseTime(end, baseline?.outAt, departureDefault, if (nextDay) chosen.plusDays(1) else chosen) { end = it } }, modifier = Modifier.fillMaxWidth()) {
                        Text("Punch Out: ${end?.let { displayTime(it, recordZone) } ?: "Choose time (optional)"}")
                    }
                    Toggle("Punch Out is the next day", nextDay) { nextDay = it; end = null }
                    if (offDay) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("OT", "C-OFF").forEach { option ->
                            FilterChip(extraWork == option, { extraWork = option }, { Text(option) })
                        }
                    }
                    if (needsShift) {
                        Text("Attendance for the corrected arrival")
                        listOf(PunchShift.HALF_DAY to "Half Day", PunchShift.SECOND_SHIFT to "Second Shift").forEach { (shift, label) ->
                            FilterChip(correctedShift == shift, { correctedShift = shift }, { Text(label) })
                        }
                    }
                    if (outTime != null) TextButton(onClick = { end = null; selectionError = "" }) {
                        Text("Clear Punch Out")
                    }
                    OutlinedTextField(
                        reason, { reason = it }, modifier = Modifier.fillMaxWidth(),
                        label = { Text("Reason for correction") }, minLines = 2,
                        isError = (validationRequested && reason.isBlank()) || reason.trim().length > 2000,
                    )
                    if (inTime != null) {
                        Text(
                            "IN ${displayTime(inTime, recordZone)} · OUT ${outTime?.let { displayTime(it, recordZone) } ?: "not recorded"} " +
                                "on $selected. Saving uses one correction.",
                            style = MaterialTheme.typography.bodySmall, color = Muted,
                        )
                    }
                    if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error)
                }
            },
            confirmButton = {
                TextButton(
                    enabled = correctionsRemaining > 0,
                    onClick = {
                        validationRequested = true
                        if (error.isBlank() && inTime != null && reason.isNotBlank() &&
                            (rec == null || rec.inAt != inTime || rec.outAt != outTime || rec.extraWork != extraWork)) {
                            run("Correction saved") {
                                store.correct(selected, inTime, outTime, reason.trim(), extraWork.takeIf { offDay },
                                    correctedShift.takeIf { needsShift })
                                dev.ontime.device.Reminders.schedule(context)
                                dialog = ""
                            }
                        }
                    },
                ) {
                    Text("Save correction")
                }
            },
            dismissButton = { TextButton(onClick = { dialog = "" }) { Text("Cancel") } },
        )
    }
    if (dialog == "leave" || dialog == "coff") {
        val onlyCompOff = dialog == "coff"
        val halfRequired = halfDayWorked || onlyCompOff
        var type by remember(dialog, selected) { mutableStateOf(if (onlyCompOff) "C-OFF" else "CL") }
        var half by remember(dialog, selected) { mutableStateOf(halfRequired) }
        AlertDialog(
            onDismissRequest = { dialog = "" },
            title = { Text(if (onlyCompOff) "Apply half-day C-OFF" else "Leave on $selected") },
            text = {
                Column {
                    if (!onlyCompOff) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf("CL", "C-OFF", "LOP").forEach {
                                FilterChip(type == it, { type = it }, label = { Text(it) })
                            }
                        }
                    }
                    if (halfRequired) {
                        Text(
                            if (type == "C-OFF") "Uses half a day of your available C-OFF balance. Your recorded punch times won’t change."
                            else "Only half-day leave can be added alongside a half-day worked.",
                            color = Muted,
                        )
                    } else {
                        Toggle("Half-day", half) { half = it }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        run("Leave saved") {
                            store.recordLeave(selected, type, if (halfRequired || half) 1 else 2)
                            dialog = ""
                        }
                    }
                ) {
                    Text("Save")
                }
            },
            dismissButton = { TextButton(onClick = { dialog = "" }) { Text("Cancel") } },
        )
    }
}

private fun dayCount(days: Double): String {
    val text = if (days % 1.0 == 0.0) days.toInt().toString() else days.toString()
    return if (days == 1.0) "$text day" else "$text days"
}
