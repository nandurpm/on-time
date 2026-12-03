package dev.ontime.device

import android.Manifest
import android.app.TimePickerDialog
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import dev.ontime.data.Store
import kotlinx.coroutines.launch
import java.io.File
import java.time.LocalTime

@Composable
private fun Toggle(title: String, checked: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f))
        Switch(checked, onCheckedChange = change)
    }
}

@Composable
fun DeviceSettings() {
    val context = LocalContext.current
    val prefs = remember { DevicePrefs(context) }
    var biometric by remember { mutableStateOf(prefs.biometric) }
    var manual by remember { mutableStateOf(prefs.manual) }
    var gps by remember { mutableStateOf(prefs.gps) }
    val location = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        gps = result.values.any { it }
        prefs.prefs.edit().putBoolean("gps", gps).apply()
    }
    var notificationStatus by remember { mutableStateOf("") }
    val notifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        notificationStatus = if (granted) "Notifications enabled" else "Notification permission is off"
        Reminders.schedule(context)
    }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Punch verification", style = MaterialTheme.typography.titleMedium)
        Toggle("Verify with phone biometrics", biometric) {
            biometric = it
            prefs.prefs.edit().putBoolean("biometric", it).apply()
        }
        if (biometric) Toggle("Allow manual fallback when unavailable", manual) {
            manual = it
            prefs.prefs.edit().putBoolean("manual", it).apply()
        }
        Toggle("Save location with each punch", gps) {
            if (it) location.launch(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION))
            else {
                gps = false
                prefs.prefs.edit().putBoolean("gps", false).apply()
            }
        }
        HorizontalDivider()
        Text("Offline reminders", style = MaterialTheme.typography.titleMedium)
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            TextButton(onClick = { notifications.launch(Manifest.permission.POST_NOTIFICATIONS) }) { Text("Allow notifications") }
        }
        if (notificationStatus.isNotEmpty()) Text(notificationStatus)
        if (Build.VERSION.SDK_INT >= 31) {
            val manager = context.getSystemService(android.app.AlarmManager::class.java)
            var exact by remember { mutableStateOf(manager?.canScheduleExactAlarms() == true) }
            val grant = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
                exact = manager?.canScheduleExactAlarms() == true
                Reminders.schedule(context)
            }
            if (!exact) TextButton(onClick = {
                val intent = android.content.Intent(android.provider.Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                    android.net.Uri.parse("package:${context.packageName}"))
                runCatching { grant.launch(intent) }.onFailure { notificationStatus = "This phone uses approximate reminder times." }
            }) { Text("Allow exact reminder times") }
        }
        val settings by Store.get(context).settings.collectAsState(initial = emptyMap())
        Reminder.values().forEach { kind ->
            var enabled by remember(kind) { mutableStateOf(prefs.prefs.getBoolean("enabled_$kind", kind.defaultEnabled)) }
            val default = when (kind) {
                Reminder.OUT -> settings["weekdayEnd"]
                Reminder.SAT -> settings["saturdayEnd"]
                else -> null
            } ?: kind.defaultTime
            var time by remember(kind, default) { mutableStateOf(LocalTime.parse(prefs.prefs.getString("time_$kind", default))) }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(kind.label, Modifier.weight(1f))
                TextButton(onClick = {
                    TimePickerDialog(context, { _, hour, minute ->
                        time = LocalTime.of(hour, minute)
                        prefs.prefs.edit().putString("time_$kind", time.toString()).apply()
                        Reminders.schedule(context)
                    }, time.hour, time.minute, false).show()
                }) { Text(time.toString()) }
                Switch(enabled, onCheckedChange = {
                    enabled = it
                    prefs.prefs.edit().putBoolean("enabled_$kind", it).apply()
                    Reminders.schedule(context)
                })
            }
        }
        HorizontalDivider()
        UpdateControl()
    }
}

@Composable
private fun UpdateControl() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var release by remember { mutableStateOf<Release?>(null) }
    var apk by remember { mutableStateOf<File?>(null) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    Text("App updates", style = MaterialTheme.typography.titleMedium)
    OutlinedButton(enabled = !busy, onClick = {
        scope.launch {
            busy = true
            release = null
            apk = null
            message = "Checking GitHub Releases…"
            try {
                release = Updater.check(context)
                message = release?.let { "Available: ${it.tag}" } ?: "You have the latest version"
            } catch (e: Exception) { message = e.localizedMessage ?: "Check failed" }
            finally { busy = false }
        }
    }) { Text("Check for updates") }
    if (message.isNotBlank()) Text(message)
    release?.let { next ->
        if (next.notes.isNotBlank()) Text(next.notes, style = MaterialTheme.typography.bodySmall)
        if (apk == null) OutlinedButton(enabled = !busy, onClick = {
            scope.launch {
                busy = true
                message = "Downloading and verifying APK…"
                try {
                    apk = Updater.download(context, next)
                    message = "Verified APK ready"
                } catch (e: Exception) { message = e.localizedMessage ?: "Download failed. Try again." }
                finally { busy = false }
            }
        }) { Text("Download update") }
    }
    apk?.let { file ->
        Button(onClick = {
            message = runCatching { if (Updater.install(context, file)) "Installation requested" else "Allow installs from ON TIME, then tap Install update again." }
                .getOrElse { it.localizedMessage ?: "Installer unavailable" }
        }) { Text("Install update") }
    }
}
