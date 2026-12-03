package dev.ontime.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import dev.ontime.data.*
import dev.ontime.device.*
import java.time.*
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.delay

val clockFormat: DateTimeFormatter = DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH)

fun displayTime(epoch: Long?, zone: ZoneId): String =
    epoch?.let { Instant.ofEpochMilli(it).atZone(zone).format(clockFormat) } ?: "—"

@Composable
fun Dashboard(
    activity: FragmentActivity,
    store: Store,
    settings: Map<String, String>,
    zone: ZoneId,
    busy: Boolean,
    run: RunAction,
) {
    val days by store.days.collectAsState(initial = emptyList())
    val leaves by store.leave.collectAsState(initial = emptyList())
    val holidays by store.holidays.collectAsState(initial = emptyList())
    val now by
        produceState(ZonedDateTime.now(zone), zone) {
            while (true) {
                value = ZonedDateTime.now(zone)
                delay(1000)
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
    val monthly = days.filter { it.date.startsWith(month) }
    val recordedIn = day?.inAt != null
    val complete = day?.outAt != null
    var confirm by remember { mutableStateOf<String?>(null) }
    var permission by remember { mutableIntStateOf(0) }
    var extra by remember { mutableStateOf("") }
    var verifying by remember { mutableStateOf(false) }
    val early =
        runCatching {
                Duration.between(now.toLocalTime().withSecond(0).withNano(0), LocalTime.parse(end))
                    .toMinutes()
                    .toInt()
            }
            .getOrDefault(0)
    val available =
        listOf(60, 120).filter { early in 1..it && monthly.none { d -> d.permissionMinutes == it } }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text("ON TIME", style = MaterialTheme.typography.titleMedium, color = Blue)
        Text(
            today.format(DateTimeFormatter.ofPattern("EEEE, d MMMM yyyy", Locale.ENGLISH)),
            color = Muted,
        )
        Column(
            Modifier.fillMaxWidth()
                .background(
                    Brush.linearGradient(listOf(Color(0xFF102A47), Color(0xFF204C77))),
                    RoundedCornerShape(20.dp),
                )
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                now.format(clockFormat),
                color = Color.White,
                style = MaterialTheme.typography.displayMedium,
            )
            Text(
                holiday?.name ?: if (off) "Weekly off" else "Today’s shift  $start – $end",
                color = Color(0xFFE0EDFA),
            )
        }
        Section(
            if (complete) "Attendance completed"
            else if (recordedIn) "Punched in" else "Ready to punch in"
        ) {
            Detail("Punch In", displayTime(day?.inAt, zone))
            Detail("Punch Out", displayTime(day?.outAt, zone))
            if (recordedIn)
                Detail(
                    "Working duration",
                    duration(
                        if (complete) day!!.workedMinutes
                        else
                            ((now.toInstant().toEpochMilli() - day!!.inAt!!) / 60000)
                                .toInt()
                                .coerceAtLeast(0)
                    ),
                )
            if (day?.secondShift == true) Detail("Shift", "Second shift")
            if (recordedIn)
                Detail(
                    "Punch location",
                    if ((if (complete) day!!.outLocation else day!!.inLocation) != null) "Captured"
                    else "Unavailable",
                )
            if (complete)
                Detail("Attendance", human(day!!.status) + if (day.late) " · Late" else "")
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = {
                        extra = ""
                        confirm = "Punch In"
                    },
                    enabled = !recordedIn && !busy && !verifying,
                    modifier = Modifier.weight(1f),
                ) {
                    Text("Punch In")
                }
                Button(
                    onClick = {
                        permission = 0
                        extra = day?.extraWork.orEmpty()
                        confirm = "Punch Out"
                    },
                    enabled = recordedIn && !complete && !busy && !verifying,
                    modifier = Modifier.weight(1f),
                ) {
                    Text("Punch Out")
                }
            }
            val prefs = DevicePrefs(activity)
            Text(
                listOf(
                        if (prefs.biometric) "Device biometric enabled" else "Manual punch",
                        if (prefs.gps) "Location optional" else "Location off",
                    )
                    .joinToString("  ·  "),
                style = MaterialTheme.typography.bodySmall,
                color = Muted,
            )
        }
        Section("This month") {
            Detail(
                "First late allowance",
                "${monthly.count { it.allowance == 1 }} / ${settings["firstLimit"] ?: "3"} used",
            )
            Detail(
                "Second late allowance",
                "${monthly.count { it.allowance == 2 }} / ${settings["secondLimit"] ?: "3"} used",
            )
            Detail(
                "Early departure permissions",
                listOf(60, 120)
                    .filter { n -> monthly.none { it.permissionMinutes == n } }
                    .joinToString(" + ") { "${it/60}h" }
                    .ifEmpty { "None" },
            )
            val clUsed =
                leaves
                    .filter { it.date.startsWith(today.year.toString()) && it.type == "CL" }
                    .sumOf { it.halfDays } / 2.0
            Detail(
                "Casual leave remaining",
                "${(settings["annualCL"]?.toDoubleOrNull() ?: 15.0) - clUsed} days",
            )
            Detail("Overtime", duration(monthly.sumOf { it.otMinutes }))
            Detail(
                "C-OFF balance",
                runCatching { "${compOffRemaining(today, days, leaves)} days" }
                    .getOrDefault("Review leave records"),
            )
        }
    }
    confirm?.let { action ->
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text(action) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Record $action for today?")
                    if (off) {
                        Text("Classify this extra working day")
                        listOf("OT", "C-OFF").forEach {
                            FilterChip(
                                selected = extra == it,
                                onClick = { extra = it },
                                label = { Text(it) },
                            )
                        }
                    } else if (action == "Punch Out" && available.isNotEmpty()) {
                        Text("Use an early departure permission?")
                        (listOf(0) + available).forEach {
                            FilterChip(
                                selected = permission == it,
                                onClick = { permission = it },
                                label = {
                                    Text(
                                        if (it == 0) "Save without permission"
                                        else "${it/60}-hour permission"
                                    )
                                },
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !off || extra.isNotEmpty(),
                    onClick = {
                        confirm = null
                        verifying = true
                        val prefs = DevicePrefs(activity)
                        verifyPunch(activity, prefs.biometric) { allowed, note ->
                            verifying = false
                            if (!allowed) run(note) {}
                            else
                                run("$action saved on this device") {
                                    val timestamp = System.currentTimeMillis()
                                    val location =
                                        if (prefs.gps) captureLocation(activity) else null
                                    val fix =
                                        location?.let {
                                            Fix(it.latitude, it.longitude, it.accuracy, it.time)
                                        }
                                    if (action == "Punch In") store.punchIn(fix, timestamp, extra)
                                    else store.punchOut(permission, extra, fix, timestamp)
                                    Reminders.schedule(activity)
                                }
                        }
                    },
                ) {
                    Text("Confirm")
                }
            },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text("Cancel") } },
        )
    }
}
