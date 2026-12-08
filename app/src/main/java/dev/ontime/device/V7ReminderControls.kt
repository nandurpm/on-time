package dev.ontime.device

import android.app.AlarmManager
import android.app.NotificationManager
import android.app.TimePickerDialog
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import dev.ontime.data.Store
import dev.ontime.ui.clockFormatFor
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

private fun v7CanScheduleExact(context: Context): Boolean =
    Build.VERSION.SDK_INT < 31 ||
        context.getSystemService(AlarmManager::class.java)?.canScheduleExactAlarms() == true

private fun v7ChannelState(manager: NotificationManager?, id: String): V7ChannelState {
    if (manager == null) return V7ChannelState.UNAVAILABLE
    val channel = manager.getNotificationChannel(id) ?: return V7ChannelState.NOT_CREATED
    if (Reminders.channelBlocked(manager, id) ||
        Build.VERSION.SDK_INT >= 28 && channel.group?.let { manager.getNotificationChannelGroup(it)?.isBlocked } == true
    ) return V7ChannelState.BLOCKED
    return if (channel.sound == null || channel.importance < NotificationManager.IMPORTANCE_DEFAULT) {
        V7ChannelState.QUIET
    } else V7ChannelState.ALLOWED
}

private fun v7OpenNotificationSettings(context: Context, channel: String? = null): Boolean {
    val appSettings = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
        .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
    val channelSettings = channel?.let {
        Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            .putExtra(Settings.EXTRA_CHANNEL_ID, it)
    }
    val details = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))
    return listOfNotNull(channelSettings, appSettings, details).any { intent ->
        runCatching { context.startActivity(intent) }.isSuccess
    }
}

private fun reminderDescription(kind: Reminder): String = when (kind) {
    Reminder.FIRST -> "Before your shift when you have not punched in."
    Reminder.URGENT -> "A second alert before your shift when you have not punched in."
    Reminder.OUT, Reminder.SAT -> "For an open regular shift. Holiday swaps follow the scheduled end for that date."
    Reminder.SECOND -> "Uses the end time calculated from an open second-shift punch."
    Reminder.HOLIDAY -> "On enabled holidays in your work calendar."
    Reminder.LUNCH -> "After a qualifying punch in on the same day."
}

@Composable
internal fun V7ReminderControls() {
    val context = LocalContext.current
    val preferences = remember(context) { DevicePrefs(context).prefs }
    val store = remember(context) { Store.get(context) }
    val settings by store.settings.collectAsState(initial = emptyMap())
    val days by store.days.collectAsState(initial = emptyList())
    val lifecycle = remember(context) {
        generateSequence(context) { (it as? ContextWrapper)?.baseContext?.takeIf { base -> base !== it } }
            .filterIsInstance<FragmentActivity>().firstOrNull()?.lifecycle
    }
    var revision by remember { mutableIntStateOf(0) }
    var settingsError by remember { mutableStateOf("") }
    val reminderErrors = remember { mutableStateMapOf<Reminder, String>() }
    DisposableEffect(preferences, lifecycle) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == null || key.startsWith("enabled_") || key.startsWith("time_")) revision++
        }
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                revision++
                settingsError = ""
            }
        }
        preferences.registerOnSharedPreferenceChangeListener(listener)
        lifecycle?.addObserver(observer)
        onDispose {
            preferences.unregisterOnSharedPreferenceChangeListener(listener)
            lifecycle?.removeObserver(observer)
        }
    }
    val exactPermission = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        revision++
        if (v7CanScheduleExact(context)) Reminders.schedule(context)
    }
    val enabled = remember(preferences, revision) {
        Reminder.values().associateWith { preferences.getBoolean("enabled_$it", it.defaultEnabled) }
    }
    val savedTimes = remember(preferences, revision) {
        Reminder.values().associateWith { preferences.getString("time_$it", null) }
    }
    val channelSpecs = remember { listOf(
        "reminders" to "Attendance reminders",
        "urgent" to "Urgent reminders",
        "lunch" to "Lunch reminder",
    ) }
    val manager = remember(context) { context.getSystemService(NotificationManager::class.java) }
    val channels = remember(context, manager, revision) {
        channelSpecs.associate { (id, _) -> id to v7ChannelState(manager, id) }
    }
    val appAllowed = remember(context, revision) { Reminders.appNotificationsAllowed(context) }
    val exact = remember(context, revision) { v7CanScheduleExact(context) }
    val zone = remember(settings) {
        runCatching { ZoneId.of(settings["timezone"] ?: "Asia/Kolkata") }.getOrDefault(ZoneId.of("Asia/Kolkata"))
    }
    val today = remember(zone, revision) { LocalDate.now(zone) }
    val todayRecord = days.firstOrNull { it.date == today.toString() }
    val clock = clockFormatFor(context)

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.medium,
            color = MaterialTheme.colorScheme.primaryContainer,
        ) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Delivery settings", style = MaterialTheme.typography.titleMedium)
                Text(
                    if (appAllowed) "ON TIME notifications are allowed in Android."
                    else "Android is blocking ON TIME notifications.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    if (exact) "Exact reminder times are allowed."
                    else "Approximate reminder times. Android may delay alerts.",
                    style = MaterialTheme.typography.bodySmall,
                )
                TextButton(onClick = {
                    settingsError = if (v7OpenNotificationSettings(context)) ""
                    else "Couldn’t open settings. Find ON TIME under Notifications in Android Settings."
                }) { Text("Open Android notification settings") }
                if (Build.VERSION.SDK_INT >= 31 && !exact) {
                    TextButton(onClick = {
                        runCatching {
                            exactPermission.launch(Intent(
                                Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:${context.packageName}"),
                            ))
                        }.onFailure { settingsError = "This phone uses approximate reminder times." }
                    }) { Text("Allow exact reminder times") }
                }
            }
        }
        if (settingsError.isNotBlank()) Text(settingsError, color = MaterialTheme.colorScheme.error)

        Text("Offline reminders", style = MaterialTheme.typography.titleMedium)
        Reminder.values().forEach { kind ->
            val saved = savedTimes[kind]
            val time = effectiveReminderTime(kind, settings, saved)
            val secondEnd = if (kind == Reminder.SECOND) todayRecord?.takeIf { it.outAt == null }?.let { day ->
                runCatching { secondShiftReminderInstant(day) }.getOrNull()?.atZone(zone)?.format(clock)
            } else null
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(kind.label, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                    Switch(
                        checked = enabled[kind] == true,
                        modifier = Modifier.semantics { contentDescription = kind.label },
                        onCheckedChange = {
                            preferences.edit().putBoolean("enabled_$kind", it).apply()
                            Reminders.schedule(context)
                        },
                    )
                }
                Text(reminderDescription(kind), style = MaterialTheme.typography.bodySmall)
                when (kind) {
                    Reminder.SECOND -> Text(secondEnd ?: "When a second shift is open", style = MaterialTheme.typography.bodyMedium)
                    Reminder.LUNCH -> Text(LUNCH_TIME.format(clock), style = MaterialTheme.typography.bodyMedium)
                    else -> TextButton(onClick = {
                        val fallback = time ?: LocalTime.MIDNIGHT
                        TimePickerDialog(context, { _, hour, minute ->
                            val picked = LocalTime.of(hour, minute)
                            if (!morningTimeAllowed(kind, picked, settings)) {
                                reminderErrors[kind] = "Choose a time before the earliest shift start (${morningCutoff(settings).format(clock)})."
                            } else {
                                reminderErrors.remove(kind)
                                preferences.edit().putString("time_$kind", picked.toString()).apply()
                                Reminders.schedule(context)
                            }
                        }, fallback.hour, fallback.minute, android.text.format.DateFormat.is24HourFormat(context)).show()
                    }, modifier = Modifier.semantics {
                        contentDescription = "Edit ${kind.label} time"
                    }) { Text(time?.format(clock) ?: "Time unavailable") }
                }
                val error = reminderErrors[kind]
                if (error != null) Text(error, color = MaterialTheme.colorScheme.error)
                else if (kind.isMorning && time == null) {
                    Text("A reminder cannot be scheduled before a midnight shift.", color = MaterialTheme.colorScheme.error)
                } else if (kind.isMorning && saved != null && saved != time?.toString()) {
                    Text("Adjusted earlier to stay ahead of your current shift.", style = MaterialTheme.typography.bodySmall)
                }
            }
            HorizontalDivider()
        }

        Text("Android reminder channels", style = MaterialTheme.typography.titleMedium)
        channelSpecs.forEach { (id, name) ->
            val channel = channels.getValue(id)
            val on = enabled.any { (kind, active) -> active && Reminders.channelFor(kind) == id }
            val delivery = v7ReminderDelivery(on, appAllowed, channel)
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(name, style = MaterialTheme.typography.titleSmall)
                Text(delivery.label, style = MaterialTheme.typography.bodyMedium)
                Text(delivery.detail, style = MaterialTheme.typography.bodySmall)
                if (channel != V7ChannelState.NOT_CREATED && channel != V7ChannelState.UNAVAILABLE) {
                    TextButton(
                        onClick = {
                            settingsError = if (v7OpenNotificationSettings(context, id)) ""
                            else "Couldn’t open settings. Find ON TIME under Notifications in Android Settings."
                        },
                    ) { Text("Open $name settings") }
                }
            }
        }
    }
}
