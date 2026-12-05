package dev.ontime.ui

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import dev.ontime.cloud.Cloud
import dev.ontime.data.*
import dev.ontime.device.DeviceSettings
import dev.ontime.device.Reminders
import dev.ontime.domain.secondShiftFullDayTarget
import dev.ontime.domain.SHIFT_CHOICE_AFTER
import dev.ontime.domain.punchInCutoff
import java.time.*
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private data class PolicyField(val key: String, val label: String, val default: String)

private val timings =
    listOf(
        PolicyField("weekdayStart", "Weekday start", "08:15"),
        PolicyField("weekdayEnd", "Weekday end", "17:00"),
        PolicyField("saturdayStart", "Saturday start", "08:15"),
        PolicyField("saturdayEnd", "Saturday end", "15:30"),
        PolicyField("latestStart", "Last Punch In", "12:30"),
        PolicyField("saturdayOtStart", "Saturday OT start (provisional)", "15:30"),
    )
private val quantities =
    listOf(
        PolicyField("firstGraceMinutes", "First late window (minutes)", "5"),
        PolicyField("secondGraceMinutes", "Second late window (minutes)", "15"),
        PolicyField("firstLimit", "First monthly allowance count", "3"),
        PolicyField("secondLimit", "Second monthly allowance count", "3"),
        PolicyField("annualCL", "Annual casual leave (days)", "15"),
        PolicyField("weekdayOtMinimum", "Minimum weekday OT (minutes)", "60"),
        PolicyField("saturdayOtMinimum", "Minimum Saturday OT (provisional, minutes)", "60"),
        PolicyField("breakMinutes", "Unpaid break (minutes)", "0"),
        PolicyField("coffMinutesPerDay", "Working minutes for one C-OFF day", ""),
    )

@Composable
fun ProfileScreen(
    activity: FragmentActivity,
    store: Store,
    settings: Map<String, String>,
    run: RunAction,
    isCurrent: Boolean,
) {
    val profile by store.profile.collectAsState(initial = Profile())
    val holidays by store.holidays.collectAsState(initial = emptyList())
    val cloudState by
        remember(activity) { Cloud.status(activity) }.collectAsState(initial = "Local storage")
    var section by rememberSaveable { mutableStateOf("") }
    var edit by remember { mutableStateOf<PolicyField?>(null) }
    var addHoliday by remember { mutableStateOf(false) }
    var unlink by remember { mutableStateOf(false) }
    var delete by remember { mutableStateOf(false) }
    var holidayDate by remember { mutableStateOf("") }
    var holidayName by remember { mutableStateOf("") }
    var greeting by remember { mutableStateOf("") }
    val conflicts by store.conflicts.collectAsState(initial = emptyList())
    val blocked by store.blockedEdits.collectAsState(initial = emptyList())
    val archived by store.archived.collectAsState(initial = emptyList())
    var conflictStream by remember { mutableStateOf<String?>(null) }
    val groups = linkedMapOf(
        "Account" to listOf("Personal details", "Cloud account"),
        "Attendance configuration" to listOf("Work schedule & rules", "Work calendar"),
        "App preferences" to listOf("Biometrics", "Location", "Notifications & reminders", "Appearance", "Backup & restore", "App updates"),
        "Support" to listOf("Help & support", "Welcome information", "About ON TIME"),
    )
    androidx.activity.compose.BackHandler(isCurrent && section.isNotEmpty()) { section = "" }
    val pages = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    val current = section
    pages.SaveableStateProvider(current) {
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (current.isEmpty()) {
            item {
                BrandHeader()
                ScreenHeading("Profile & settings", "Manage your account and attendance preferences")
            }
            item {
                Section("") {
                    androidx.compose.foundation.layout.Column(
                        Modifier.fillMaxWidth(),
                        horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        ProfileAvatar(profile, 64.dp)
                        Text(profile.name.ifBlank { "Personal profile" }, style = MaterialTheme.typography.titleLarge)
                        val details = listOf(profile.designation, profile.company).filter(String::isNotBlank)
                        if (details.isNotEmpty()) Text(details.joinToString(" · "), color = Muted)
                        val connected = Cloud.email(activity) != null
                        StatusPill(if (connected) "Cloud account connected" else "Local profile", if (connected) Green else Blue)
                        Cloud.lastSynced(activity).takeIf { connected && it > 0 }?.let {
                            Text("Last synced ${java.text.DateFormat.getDateTimeInstance().format(java.util.Date(it))}",
                                color = Muted, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                        }
                    }
                }
            }
        } else item {
            TextButton(onClick = { section = "" }) { Text("Back to profile") }
            PageTitle(current)
        }
        groups.forEach { (group, titles) ->
            if (current.isEmpty()) item {
                Text(group, style = MaterialTheme.typography.titleMedium, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                    color = Ink, modifier = Modifier.padding(start = 4.dp, top = 6.dp))
            }
            titles.filter { current.isEmpty() || current == it }.forEach { title ->
            item {
                val description = when (title) {
                    "Personal details" -> "Name, phone and profile photo"
                    "Work schedule & rules" -> "Shift times and attendance policy"
                    "Work calendar" -> "Holidays and weekly schedule"
                    "Biometrics" -> "Fingerprint verification and manual fallback"
                    "Location" -> "Save location with attendance punches"
                    "Notifications & reminders" -> "Punch alerts and exact alarm settings"
                    "Appearance" -> "Light, dark or system theme"
                    "App updates" -> "Check for signed updates"
                    "Help & support" -> "Open the project issue tracker"
                    "Welcome information" -> "Review the ON TIME introduction"
                    "About ON TIME" -> "Installed version and project information"
                    "Cloud account" -> if (Cloud.email(activity) == null) "Create an account or sign in" else cloudState
                    else -> "Export or restore attendance data"
                }
                val tint = when (title) {
                    "Work schedule & rules" -> Purple
                    "Work calendar" -> Green
                    "Device settings" -> Blue
                    "Cloud account" -> Green
                    "Appearance" -> Purple
                    "Backup & restore" -> Orange
                    else -> Blue
                }
                if (current.isEmpty()) SettingsSection(
                    title = if (title == "Cloud account") "Cloud account" else title,
                    description = description,
                    badge = when (title) { "Personal details" -> "person"; "Work schedule & rules" -> "clock"; else -> "card" },
                    tint = tint,
                    expanded = false,
                    onToggle = { section = title },
                    opensPage = true,
                ) {}
                else Section("") {
                        when (title) {
                            "Personal details" -> ProfileEditor(profile, store, run)
                            "Work schedule & rules" -> {
                                Text(
                                    "Leaving before the scheduled shift end counts as a half-day unless a valid early-departure permission applies. To cover the other half with C-OFF, record half-day C-OFF in History.",
                                    style = MaterialTheme.typography.bodySmall, color = Muted,
                                )
                                (timings +
                                        quantities +
                                        PolicyField("timezone", "Time zone", "Asia/Kolkata"))
                                    .forEach { field ->
                                        TextButton(onClick = { edit = field }) {
                                            Detail(
                                                field.label,
                                                (settings[field.key] ?: field.default).ifEmpty {
                                                    "Unset"
                                                },
                                            )
                                        }
                                    }
                                val enabledDays =
                                    (settings["workingDays"] ?: "1,2,3,4,5,6")
                                        .split(",")
                                        .mapNotNull { it.toIntOrNull() }
                                        .toSet()
                                DayOfWeek.values().forEach { day ->
                                    Toggle(
                                        day.getDisplayName(
                                            java.time.format.TextStyle.FULL,
                                            Locale.ENGLISH,
                                        ),
                                        day.value in enabledDays,
                                    ) { on ->
                                        val days =
                                            if (on) enabledDays + day.value
                                            else enabledDays - day.value
                                        run("") {
                                            store.setting(
                                                "workingDays",
                                                days.sorted().joinToString(","),
                                            )
                                            Reminders.schedule(activity)
                                        }
                                    }
                                }
                                val clock = clockFormatFor(activity)
                                val shiftCutoff = punchInCutoff(
                                    runCatching { LocalTime.parse(settings["latestStart"] ?: "12:30") }
                                        .getOrDefault(LocalTime.of(12, 30)),
                                )
                                val firstSlotEnd = LocalTime.of(11, 30)
                                val firstTarget = secondShiftFullDayTarget(firstSlotEnd).format(clock)
                                val secondTarget = secondShiftFullDayTarget(firstSlotEnd.plusMinutes(1)).format(clock)
                                Text("Punch In after ${SHIFT_CHOICE_AFTER.format(clock)} and up to ${shiftCutoff.format(clock)} asks you to choose Half Day or Second Shift. Second Shift earns a full day at $firstTarget for arrivals through ${firstSlotEnd.format(clock)} and at $secondTarget for later arrivals.",
                                    style = MaterialTheme.typography.bodySmall, color = Muted)
                                Toggle(
                                    "Include paid leave in attendance percentage",
                                    settings["includePaidLeave"] == "true",
                                ) {
                                    run("") { store.setting("includePaidLeave", it.toString()) }
                                }
                            }
                            "Work calendar" -> {
                                CalendarImport(store, run)
                                Text("Bundled Tamil Nadu holiday packs add missing dates and keep your calendar edits.",
                                    style = MaterialTheme.typography.bodySmall, color = Muted)
                                val calendarToday = LocalDate.now(runCatching { ZoneId.of(settings["timezone"] ?: "Asia/Kolkata") }
                                    .getOrDefault(ZoneId.of("Asia/Kolkata")))
                                val reviewYear = if (calendarToday.monthValue >= 10) calendarToday.year + 1 else calendarToday.year
                                if (needsHolidayReview(reviewYear, holidays)) {
                                    Text("Review the $reviewYear work calendar. Import public holidays or add your company dates.",
                                        style = MaterialTheme.typography.bodyMedium, color = Orange)
                                }
                                bundledHolidayPacks.keys.sorted().forEach { year ->
                                    OutlinedButton(onClick = {
                                        run("Imported Tamil Nadu holidays for $year") {
                                            store.importHolidayPack(year)
                                            Reminders.schedule(activity)
                                        }
                                    }) { Text("Import $year holiday pack") }
                                }
                                OutlinedButton(
                                    onClick = {
                                        holidayDate = ""
                                        holidayName = ""
                                        greeting = ""
                                        addHoliday = true
                                    }
                                ) {
                                    Text("Add holiday")
                                }
                                holidays
                                    .sortedBy { it.date }
                                    .forEach { h ->
                                        Row(Modifier.fillMaxWidth()) {
                                            TextButton(
                                                onClick = {
                                                    holidayDate = h.date
                                                    holidayName = h.name
                                                    greeting = h.greeting
                                                    addHoliday = true
                                                },
                                                modifier = Modifier.weight(1f),
                                            ) {
                                                Text("${h.date}  ·  ${h.name}")
                                            }
                                            Switch(
                                                h.enabled,
                                                modifier = Modifier.align(androidx.compose.ui.Alignment.CenterVertically)
                                                    .semantics { contentDescription = "${h.name} enabled" },
                                                onCheckedChange = { value ->
                                                    run("") {
                                                        store.setHoliday(
                                                            h.date,
                                                            h.name,
                                                            h.greeting,
                                                            value,
                                                        )
                                                        Reminders.schedule(activity)
                                                    }
                                                },
                                            )
                                        }
                                    }
                            }
                            "Appearance" -> {
                                ChoiceRow(listOf("System", "Light", "Dark"), settings["appearance"] ?: "System") { mode ->
                                    run("") { store.setting("appearance", mode) }
                                }
                                if (android.os.Build.VERSION.SDK_INT >= 31) {
                                    Toggle("Match wallpaper colors", settings["dynamicColors"] == "true") {
                                        run("") { store.setting("dynamicColors", it.toString()) }
                                    }
                                }
                            }
                            "Biometrics" -> DeviceSettings("biometrics")
                            "Location" -> DeviceSettings("location")
                            "Notifications & reminders" -> DeviceSettings("reminders")
                            "App updates" -> DeviceSettings("updates")
                            "Help & support" -> TextButton(onClick = {
                                run("") {
                                    activity.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW,
                                        android.net.Uri.parse("https://github.com/nandurpm/on-time/issues")))
                                }
                            }) { Text("Open GitHub issues") }
                            "Welcome information" -> WelcomeScreen(onContinue = { section = "" })
                            "About ON TIME" -> {
                                Text("ON TIME · ${dev.ontime.BuildConfig.VERSION_NAME}")
                                Text("Personal attendance and punch tracker", color = Muted)
                            }
                            "Backup & restore" -> BackupControls(store, run)
                            "Cloud account" -> {
                                conflicts.forEach { conflict ->
                                    Text("Concurrent changes · ${conflict.key}")
                                    if (conflict.kind == "day_void") {
                                        Text("Cloud removed attendance for ${conflict.key}. Applying the removal deletes the local entry and archives pending edits.",
                                            color = Muted)
                                    }
                                    if (conflict.kind == "day" || conflict.kind == "correction") {
                                        val remote =
                                            runCatching { org.json.JSONObject(conflict.payload) }
                                                .getOrNull()
                                        Text(
                                            "Cloud record · ${remote?.optString("date") ?: conflict.key}"
                                        )
                                        remote
                                            ?.optLong("inAt")
                                            ?.takeIf { it > 0 }
                                            ?.let { stamp ->
                                                Text(
                                                    "Cloud Punch In · ${localStamp(stamp, settings)}"
                                                )
                                            }
                                    }
                                    if (conflict.kind == "missing") Text("No cloud record for this edit")
                                    OutlinedButton(onClick = { conflictStream = conflict.stream }) {
                                        Text(if (conflict.kind == "day_void") "Review cloud removal" else "Review conflict")
                                    }
                                }
                                blocked.filter { edit -> conflicts.none { it.stream == edit.stream } }.forEach { edit ->
                                    Text("${edit.key} · ${edit.error}", color = Muted)
                                    TextButton(onClick = {
                                        run("Retry requested") { store.retryRejected(edit.id); Cloud.sync(activity) }
                                    }) { Text("Retry edit") }
                                }
                                if (archived.isNotEmpty()) {
                                    Text("Archived local edits")
                                    archived.forEach {
                                        Text(
                                            "${it.stream} · ${localStamp(it.archivedAt, settings)}"
                                        )
                                        it.issue?.let { issue -> Text(issue, style = MaterialTheme.typography.bodySmall) }
                                    }
                                }
                                val email = Cloud.email(activity)
                                Text(email ?: "Local profile", color = Ink)
                                Text(cloudState, color = Muted)
                                val pending by store.pendingCount.collectAsState(initial = 0)
                                if (pending > 0) Detail("Pending changes", pending.toString())
                                Cloud.lastSynced(activity).takeIf { it > 0 }?.let {
                                    Text("Last synced ${java.text.DateFormat.getDateTimeInstance().format(java.util.Date(it))}", color = Muted)
                                }
                                if (email == null) {
                                    SignInForm(activity) {}
                                    TextButton(onClick = { unlink = true }) { Text("Unlink local profile") }
                                } else {
                                    Button(
                                        onClick = { run("Sync requested") { Cloud.sync(activity) } }
                                    ) {
                                        Text("Sync now")
                                    }
                                    OutlinedButton(
                                        onClick = { run("") { Cloud.signOut(activity) } }
                                    ) {
                                        Text("Sign out")
                                    }
                                    TextButton(onClick = { delete = true }) {
                                        Text(
                                            "Delete cloud account",
                                            color = MaterialTheme.colorScheme.error,
                                        )
                                    }
                                }
                            }
                        }
                }
            }
        }
    }
    }
    }
    edit?.let { field ->
        var value by remember(field) { mutableStateOf(settings[field.key] ?: field.default) }
        var error by remember(field) { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { edit = null },
            title = { Text(field.label) },
            text = {
                Column {
                    OutlinedTextField(
                        value,
                        { value = it },
                        singleLine = true,
                        label = { Text(if (field in timings) "Time (HH:mm)" else field.label) },
                    )
                    if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error)
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val normalized =
                            runCatching {
                                    when {
                                        field.key == "coffMinutesPerDay" && value.isBlank() -> ""
                                        field.key == "annualCL" ->
                                            value
                                                .trim()
                                                .toDouble()
                                                .also { require(it.isFinite() && it >= 0) }
                                                .toString()
                                        field.key == "timezone" -> ZoneId.of(value.trim()).id
                                        field in timings ->
                                            LocalTime.parse(value.trim())
                                                .format(
                                                    java.time.format.DateTimeFormatter.ofPattern(
                                                        "HH:mm"
                                                    )
                                                )
                                        else ->
                                            value
                                                .trim()
                                                .toInt()
                                                .also { require(it >= 0) }
                                                .toString()
                                    }
                                }
                                .getOrNull()
                        if (normalized == null) error = "Enter a valid value."
                        else
                            run("Setting saved") {
                                store.setting(field.key, normalized)
                                Reminders.schedule(activity)
                                edit = null
                            }
                    }
                ) {
                    Text("Save")
                }
            },
            dismissButton = { TextButton(onClick = { edit = null }) { Text("Cancel") } },
        )
    }
    if (addHoliday) {
        val valid =
            runCatching { LocalDate.parse(holidayDate) }.isSuccess && holidayName.isNotBlank()
        AlertDialog(
            onDismissRequest = { addHoliday = false },
            title = { Text("Calendar holiday") },
            text = {
                Column {
                    OutlinedTextField(
                        holidayDate,
                        { holidayDate = it },
                        label = { Text("Date (YYYY-MM-DD)") },
                    )
                    OutlinedTextField(
                        holidayName,
                        { holidayName = it },
                        label = { Text("Holiday name") },
                    )
                    OutlinedTextField(
                        greeting,
                        { greeting = it },
                        label = { Text("Tamil greeting (optional)") },
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = valid,
                    onClick = {
                        run("Holiday saved") {
                            store.setHoliday(holidayDate, holidayName.trim(), greeting.trim(), true)
                            Reminders.schedule(activity)
                            addHoliday = false
                        }
                    },
                ) {
                    Text("Save")
                }
            },
            dismissButton = { TextButton(onClick = { addHoliday = false }) { Text("Cancel") } },
        )
    }
    conflictStream?.let { stream ->
        AlertDialog(
            onDismissRequest = { conflictStream = null },
            title = { Text("Resolve sync conflict?") },
            text = {
                val missing = conflicts.any { it.stream == stream && it.kind == "missing" }
                val dayVoid = conflicts.any { it.stream == stream && it.kind == "day_void" }
                Text(when {
                    dayVoid -> "The cloud removed this date. Applying the removal deletes its local attendance entry and archives pending edits. Cancel leaves it for review."
                    missing -> "This edit remains available in the archive. The unresolved record will be removed from your attendance ledger."
                    else -> "The cloud copy replaces this local record. Your pending local edits will be archived for review."
                })
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        run("Cloud copy applied") {
                            store.acceptRemote(stream)
                            conflictStream = null
                        }
                    }
                ) {
                    Text(if (conflicts.any { it.stream == stream && it.kind == "day_void" })
                        "Apply cloud removal" else "Take cloud copy")
                }
            },
            dismissButton = {
                if (stream.substringBefore('/') in setOf("profile", "setting", "holiday", "leave") &&
                    conflicts.any { it.stream == stream && it.kind != "missing" }) {
                    TextButton(onClick = {
                        run("Local copy queued") {
                            store.keepLocal(stream)
                            conflictStream = null
                            Cloud.sync(activity)
                        }
                    }) { Text("Keep mine") }
                } else TextButton(onClick = { conflictStream = null }) { Text("Cancel") }
            },
        )
    }
    if (unlink) AlertDialog(
        onDismissRequest = { unlink = false },
        title = { Text("Unlink local profile?") },
        text = { Text("Attendance remains on this device. Pending edits are archived and will stop syncing to the previous account.") },
        confirmButton = {
            TextButton(onClick = {
                run("Local profile unlinked") { Cloud.unlinkLocal(activity); unlink = false }
            }) { Text("Unlink") }
        },
        dismissButton = { TextButton(onClick = { unlink = false }) { Text("Cancel") } },
    )
    if (delete)
        AlertDialog(
            onDismissRequest = { delete = false },
            title = { Text("Delete cloud account?") },
            text = {
                Text(
                    "This permanently deletes the signed-in account and its cloud attendance records. Attendance history stays on this device. Your external sign-in account is unaffected."
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        run("Cloud account deleted") {
                            Cloud.deleteAccount(activity)
                            delete = false
                        }
                    }
                ) {
                    Text("Delete account")
                }
            },
            dismissButton = { TextButton(onClick = { delete = false }) { Text("Cancel") } },
        )
}

@Composable
private fun ProfileEditor(profile: Profile, store: Store, run: RunAction) {
    var form by remember(profile) { mutableStateOf(profile) }
    val context = LocalContext.current
    val photo =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null)
                run("") {
                    context.contentResolver.takePersistableUriPermission(
                        uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION,
                    )
                    form = form.copy(photo = uri.toString())
                }
        }
    if (form.photo.isNotBlank()) ProfilePhoto(form.photo)
    TextButton(onClick = { photo.launch(arrayOf("image/*")) }) { Text("Choose profile photograph") }
    if (form.photo.isNotBlank())
        TextButton(onClick = { form = form.copy(photo = "") }) { Text("Remove photograph") }
    OutlinedTextField(
        form.name,
        { form = form.copy(name = it) },
        label = { Text("Employee name") },
        singleLine = true,
    )
    OutlinedTextField(
        form.phone,
        { form = form.copy(phone = it) },
        label = { Text("Phone number") },
        singleLine = true,
    )
    OutlinedTextField(
        form.company,
        { form = form.copy(company = it) },
        label = { Text("Company") },
        singleLine = true,
    )
    OutlinedTextField(
        form.employeeId,
        { form = form.copy(employeeId = it) },
        label = { Text("Employee ID (optional)") },
        singleLine = true,
    )
    OutlinedTextField(
        form.designation,
        { form = form.copy(designation = it) },
        label = { Text("Designation (optional)") },
        singleLine = true,
    )
    Button(onClick = { run("Profile saved") { store.saveProfile(form) } }) { Text("Save profile") }
}

@Composable
internal fun BackupControls(store: Store, run: RunAction) {
    val context = LocalContext.current
    var automatic by remember { mutableStateOf(AutomaticBackup.destination(context) != null) }
    val backupStatus by remember(context) { AutomaticBackup.observeStatus(context) }
        .collectAsState(initial = AutomaticBackup.status(context))
    var destinationChoice by remember { mutableStateOf("") }
    var pendingPassword by remember { mutableStateOf("") }
    val backupFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        val password = pendingPassword
        pendingPassword = ""
        if (uri != null && password.length >= 12) run("Encrypted daily backup enabled") {
            AutomaticBackup.select(context, uri, password)
            automatic = true
        }
    }
    var restoreUri by remember { mutableStateOf<Uri?>(null) }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        val password = pendingPassword
        pendingPassword = ""
        if (uri != null && password.length >= 12) run("Encrypted backup saved") {
            withContext(Dispatchers.IO) {
                val data = BackupEncryption.seal(store.backup(), password)
                requireNotNull(context.contentResolver.openOutputStream(uri, "wt")).bufferedWriter().use { it.write(data) }
            }
        }
    }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { restoreUri = it }
    Text("Backups include attendance and saved punch locations. Keep the passphrase to restore on another device.")
    Detail("Automatic backup", if (automatic) "Encrypted daily" else "Off")
    if (automatic) {
        val backupError = backupStatus.error
        val lastSuccess = backupStatus.lastSuccess
        val lastAttempt = backupStatus.lastAttempt
        val backupMessage = when {
            backupError != null -> backupError
            lastSuccess != null -> "Last successful backup · ${java.text.DateFormat.getDateTimeInstance().format(java.util.Date(lastSuccess))}"
            lastAttempt != null -> "Backup attempt started · ${java.text.DateFormat.getDateTimeInstance().format(java.util.Date(lastAttempt))}"
            else -> "Your first encrypted backup is scheduled."
        }
        Text(backupMessage, color = if (backupError != null) Orange else Muted,
            style = MaterialTheme.typography.bodySmall)
        OutlinedButton(onClick = { AutomaticBackup.runNow(context) }) { Text("Create backup now") }
    }
    OutlinedButton(onClick = { destinationChoice = "Daily backup" }) {
        Text(if (automatic) "Change daily backup settings" else "Set up encrypted daily backup")
    }
    if (automatic) TextButton(onClick = {
        AutomaticBackup.stop(context)
        automatic = false
    }) { Text("Turn off automatic backup") }
    OutlinedButton(onClick = { destinationChoice = "Save backup" }) { Text("Save encrypted backup") }
    OutlinedButton(onClick = { open.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) }) {
        Text("Restore from backup")
    }
    if (destinationChoice.isNotEmpty()) BackupPassphraseDialog(destinationChoice, creating = true,
        close = { destinationChoice = "" }) { password ->
        pendingPassword = password
        val daily = destinationChoice == "Daily backup"
        destinationChoice = ""
        if (daily) backupFolder.launch(null) else save.launch("ON-TIME-backup-${LocalDate.now()}.ontime")
    }
    restoreUri?.let { uri ->
        BackupPassphraseDialog("Restore backup", creating = false, close = { restoreUri = null }) { password ->
            run("Backup restored") {
                val json = withContext(Dispatchers.IO) {
                    val file = requireNotNull(context.contentResolver.openInputStream(uri)).bufferedReader().use { reader ->
                        val buffer = CharArray(8192)
                        buildString {
                            while (true) {
                                val count = reader.read(buffer)
                                if (count < 0) break
                                require(length + count <= MAX_BACKUP_CHARS) { "Backup exceeds the restore size limit." }
                                append(buffer, 0, count)
                            }
                        }
                    }
                    BackupEncryption.open(file, password)
                }
                store.restore(json)
                restoreUri = null
                Reminders.schedule(context)
            }
        }
    }
}

@Composable
private fun BackupPassphraseDialog(title: String, creating: Boolean, close: () -> Unit, proceed: (String) -> Unit) {
    var password by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    val mask = androidx.compose.ui.text.input.PasswordVisualTransformation()
    AlertDialog(
        onDismissRequest = close,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(if (creating) "Use at least 12 characters. Save the passphrase somewhere private."
                    else "Restore to a fresh local profile. Leave the passphrase blank for an older JSON backup.")
                OutlinedTextField(password, { password = it }, label = { Text("Backup passphrase") },
                    singleLine = true, visualTransformation = mask)
                if (creating) OutlinedTextField(confirm, { confirm = it }, label = { Text("Repeat passphrase") },
                    singleLine = true, visualTransformation = mask)
            }
        },
        confirmButton = {
            TextButton(enabled = !creating || (password.length >= 12 && password == confirm),
                onClick = { proceed(password) }) { Text(if (creating) "Choose location" else "Restore") }
        },
        dismissButton = { TextButton(onClick = close) { Text("Cancel") } },
    )
}

private fun localStamp(epoch: Long, settings: Map<String, String>): String {
    val zone = runCatching { ZoneId.of(settings["timezone"] ?: "Asia/Kolkata") }.getOrDefault(ZoneId.of("Asia/Kolkata"))
    return java.time.format.DateTimeFormatter.ofPattern("d MMM yyyy, h:mm a", Locale.getDefault())
        .format(Instant.ofEpochMilli(epoch).atZone(zone))
}
