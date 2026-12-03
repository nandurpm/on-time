package dev.ontime.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import dev.ontime.data.*
import java.time.*
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
fun History(store: Store, settings: Map<String, String>, zone: ZoneId, run: RunAction) {
    val today = LocalDate.now(zone)
    val all by store.days.collectAsState(initial = emptyList())
    val holidays by store.holidays.collectAsState(initial = emptyList())
    val leaves by store.leave.collectAsState(initial = emptyList())
    var monthText by rememberSaveable { mutableStateOf(YearMonth.from(today).toString()) }
    val month = YearMonth.parse(monthText)
    var selected by rememberSaveable { mutableStateOf(today.toString()) }
    var calendar by rememberSaveable { mutableStateOf(true) }
    var filter by rememberSaveable { mutableStateOf("All") }
    var dialog by remember { mutableStateOf("") }
    val byDate = all.associateBy { it.date }
    val holidayMap = holidays.filter { it.enabled }.associateBy { it.date }
    val leaveMap = leaves.groupBy { it.date }
    val workdays = (settings["workingDays"] ?: "1,2,3,4,5,6").split(",").map(String::trim)
    val dates = (1..month.lengthOfMonth()).map { month.atDay(it) }
    fun label(date: LocalDate): String {
        val key = date.toString()
        val record = byDate[key]
        return when {
            record?.inAt != null && record.outAt == null && date < today -> "Missing Punch Out"
            record != null -> human(record.status)
            !leaveMap[key].isNullOrEmpty() -> leaveMap[key].orEmpty().joinToString { it.type }
            key in holidayMap -> holidayMap.getValue(key).name
            date.dayOfWeek.value.toString() !in workdays -> "Weekly off"
            else -> "No entry"
        }
    }
    fun tint(date: LocalDate): Color? {
        val key = date.toString()
        val day = byDate[key]
        return when {
            day?.status == "HALF_DAY" -> Orange
            day?.late == true -> Orange
            day?.inAt != null -> Green
            key in holidayMap -> Rose
            !leaveMap[key].isNullOrEmpty() -> Blue
            date.dayOfWeek.value.toString() !in workdays -> Purple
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
                "Weekly off" -> date.dayOfWeek.value.toString() !in workdays && key !in holidayMap
                "C-OFF" ->
                    d?.extraWork == "C-OFF" || leaveMap[key].orEmpty().any { it.type == "C-OFF" }
                "Missing punch" -> d?.inAt != null && d.outAt == null && date < today
                else ->
                    d != null ||
                        key in holidayMap ||
                        key in leaveMap ||
                        date.dayOfWeek.value.toString() !in workdays
            }
        }
    val chosen = LocalDate.parse(selected)
    val corrections by store.corrections.collectAsState(initial = emptyList())
    val rec = byDate[selected]
    fun navigate(delta: Long) {
        val next = month.plusMonths(delta)
        monthText = next.toString()
        selected = next.atDay(1).toString()
    }
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                BrandHeader()
                SkylineHeader("Attendance History", month.format(DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ENGLISH)))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (calendar) {
                        Button({ calendar = true }, Modifier.weight(1f)) { Text("Calendar") }
                        OutlinedButton({ calendar = false }, Modifier.weight(1f)) { Text("Entries") }
                    } else {
                        OutlinedButton({ calendar = true }, Modifier.weight(1f)) { Text("Calendar") }
                        Button({ calendar = false }, Modifier.weight(1f)) { Text("Entries") }
                    }
                }
                if (!calendar) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    TextButton({ navigate(-1) }) { Text("Previous month") }
                    TextButton({ navigate(1) }) { Text("Next month") }
                }
            }
        }
        if (calendar) item {
            Section(month.format(DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ENGLISH))) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    TextButton(onClick = { navigate(-1) }) { Text("Previous") }
                    TextButton(
                        onClick = {
                            monthText = YearMonth.from(today).toString()
                            selected = today.toString()
                        }
                    ) {
                        Text("Today")
                    }
                    TextButton(onClick = { navigate(1) }) { Text("Next") }
                }
                Row {
                    listOf("M", "T", "W", "T", "F", "S", "S").forEach {
                        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                            Text(it, color = Muted)
                        }
                    }
                }
                val offset = month.atDay(1).dayOfWeek.value - 1
                for (week in 0 until (offset + dates.size + 6) / 7) Row {
                    for (i in 0..6) {
                        val date = dates.getOrNull(week * 7 + i - offset)
                        Box(
                            Modifier.weight(1f)
                                .height(42.dp)
                                .background(
                                    if (date == chosen) Blue else date?.let { tint(it)?.copy(alpha = .13f) } ?: Color.Transparent,
                                    RoundedCornerShape(12.dp),
                                )
                                .clickable(
                                    enabled = date != null,
                                    onClick = { selected = date.toString() },
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (date != null)
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(
                                        date.dayOfMonth.toString(),
                                        color = if (date == chosen) Color.White else Ink,
                                    )
                                    if (
                                        date.toString() in byDate ||
                                            date.toString() in holidayMap ||
                                            date.toString() in leaveMap
                                    )
                                        Box(
                                            Modifier.size(4.dp)
                                                .background(
                                                    if (date == chosen) Color.White else Blue,
                                                    RoundedCornerShape(2.dp),
                                                )
                                        )
                                }
                        }
                    }
                }
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    StatusPill("Present", Green)
                    StatusPill("Late / half-day", Orange)
                    StatusPill("Weekly off", Purple)
                    StatusPill("Holiday", Rose)
                }
            }
        }
        item {
            Section(chosen.format(DateTimeFormatter.ofPattern("EEE, d MMM", Locale.ENGLISH))) {
                StatusPill(label(chosen), tint(chosen) ?: Blue)
                Detail("Punch In", displayTime(rec?.inAt, zone))
                Detail("Punch Out", displayTime(rec?.outAt, zone))
                rec?.let {
                    Detail("Working duration", duration(it.workedMinutes))
                    if (it.late) Detail("Arrival", "Late")
                    if (it.otMinutes > 0) Detail("Overtime", duration(it.otMinutes))
                }
                corrections
                    .filter { it.date == selected }
                    .forEach {
                        Text("Correction · ${it.reason}", color = Muted)
                        Detail(
                            "Original",
                            displayTime(it.originalIn, zone) +
                                " – " +
                                displayTime(it.originalOut, zone),
                        )
                        Detail(
                            "Corrected",
                            displayTime(it.correctedIn, zone) +
                                " – " +
                                displayTime(it.correctedOut, zone),
                        )
                    }
                holidayMap[selected]?.let { Text(it.greeting, color = Muted) }
                leaveMap[selected].orEmpty().forEach { Detail(it.type, "${it.halfDays/2.0} days") }
                Row {
                    TextButton(onClick = { dialog = "correct" }, enabled = chosen <= today) {
                        Text("Correct punches")
                    }
                    TextButton(onClick = { dialog = "leave" }) { Text("Record leave") }
                }
            }
        }
        item { Text("Attendance entries", style = MaterialTheme.typography.titleLarge) }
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
        if (filtered.isEmpty()) item { Text("No matching entries this month.", color = Muted) }
        items(filtered, key = { it.toString() }) { date ->
            Surface(
                onClick = { selected = date.toString() },
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically) {
                        Text(date.format(DateTimeFormatter.ofPattern("EEE, d MMM", Locale.ENGLISH)))
                        StatusPill(label(date), tint(date) ?: Blue)
                    }
                    val record = byDate[date.toString()]
                    if (record?.inAt != null) {
                        Detail("In ${displayTime(record.inAt, zone)}  ·  Out ${displayTime(record.outAt, zone)}",
                            duration(record.workedMinutes))
                    }
                }
            }
        }
    }
    if (dialog == "correct") {
        val local: (Long?) -> String = { ms ->
            ms?.let {
                Instant.ofEpochMilli(it)
                    .atZone(zone)
                    .toLocalTime()
                    .format(DateTimeFormatter.ofPattern("HH:mm"))
            } ?: ""
        }
        var arrival by remember(selected) { mutableStateOf(local(rec?.inAt)) }
        var end by remember(selected) { mutableStateOf(local(rec?.outAt)) }
        var reason by remember { mutableStateOf("") }
        var error by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { dialog = "" },
            title = { Text("Correct $selected") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(
                        arrival,
                        { arrival = it },
                        label = { Text("Punch In (HH:mm)") },
                        singleLine = true,
                    )
                    OutlinedTextField(
                        end,
                        { end = it },
                        label = { Text("Punch Out (optional, HH:mm)") },
                        singleLine = true,
                    )
                    OutlinedTextField(
                        reason,
                        { reason = it },
                        label = { Text("Reason for correction") },
                    )
                    if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error)
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val pair =
                            runCatching {
                                    fun epoch(s: String) =
                                        chosen
                                            .atTime(LocalTime.parse(s))
                                            .atZone(zone)
                                            .toInstant()
                                            .toEpochMilli()
                                    val i = epoch(arrival)
                                    val o = end.takeIf { it.isNotBlank() }?.let { epoch(it) }
                                    require(o == null || o > i)
                                    require(reason.isNotBlank())
                                    i to o
                                }
                                .getOrNull()
                        if (pair == null)
                            error = "Enter valid times in 24-hour format and a reason."
                        else
                            run("Correction saved") {
                                store.correct(selected, pair.first, pair.second, reason.trim())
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
    if (dialog == "leave") {
        var type by remember { mutableStateOf("CL") }
        var half by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { dialog = "" },
            title = { Text("Leave on $selected") },
            text = {
                Column {
                    listOf("CL", "C-OFF", "LOP").forEach {
                        FilterChip(type == it, { type = it }, label = { Text(it) })
                    }
                    Toggle("Half-day", half) { half = it }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        run("Leave saved") {
                            store.recordLeave(selected, type, if (half) 1 else 2)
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
