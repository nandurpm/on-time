package dev.ontime.device

import android.Manifest
import android.app.TimePickerDialog
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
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
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import dev.ontime.data.Store
import dev.ontime.ui.Blue
import dev.ontime.ui.Muted
import dev.ontime.ui.PaleBlue
import kotlinx.coroutines.CancellationException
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
        DeviceSettingHeading("Punch verification", "Choose how punches are verified on this phone.")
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
        DeviceSettingHeading("Offline reminders", "Set the alerts you want, even without a connection.")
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
internal fun AvailableUpdateNotice(activity: FragmentActivity) {
    UpdateControl(automaticActivity = activity)
}

@Composable
private fun UpdateControl(automaticActivity: FragmentActivity? = null) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var release by remember { mutableStateOf<Release?>(null) }
    var apk by remember { mutableStateOf<File?>(null) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    val download: (Release) -> Unit = { next ->
        if (!busy) {
            busy = true
            scope.launch {
                message = "Downloading and verifying APK…"
                try {
                    apk = Updater.download(context, next)
                    message = "Verified APK ready"
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    message = e.localizedMessage ?: "Download failed. Try again."
                } finally {
                    busy = false
                }
            }
        }
    }
    val install: (File) -> Unit = { file ->
        message = runCatching {
            if (Updater.install(context, file)) "Installation requested"
            else "Allow installs from ON TIME, then tap Install update again."
        }.getOrElse { it.localizedMessage ?: "Installer unavailable" }
    }
    if (automaticActivity != null) {
        DisposableEffect(automaticActivity) {
            var lastCheck = -5 * 60_000L
            val lifecycle = automaticActivity.lifecycle
            val observer = LifecycleEventObserver { _, event ->
                val now = SystemClock.elapsedRealtime()
                if (event == Lifecycle.Event.ON_RESUME && release == null && !busy &&
                    now - lastCheck >= 5 * 60_000L
                ) {
                    lastCheck = now
                    busy = true
                    scope.launch {
                        try {
                            release = Updater.check(context)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            // An offline or unavailable feed must not interfere with attendance.
                        } finally {
                            busy = false
                        }
                    }
                }
            }
            lifecycle.addObserver(observer)
            onDispose { lifecycle.removeObserver(observer) }
        }
        if (release == null) return
        Surface(
            modifier = Modifier.fillMaxWidth(),
            color = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        ) {
            Column(Modifier.statusBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp)) {
                Text("ON TIME ${release?.tag} available", style = MaterialTheme.typography.titleSmall)
                UpdateActions(release, apk, busy, message, showNotes = false,
                    onDownload = download, onInstall = install,
                )
            }
        }
        return
    }

    DeviceSettingHeading("App updates", "Check for a newer signed version from GitHub Releases.")
    OutlinedButton(enabled = !busy, onClick = {
        busy = true
        scope.launch {
            release = null
            apk = null
            message = "Checking GitHub Releases…"
            try {
                release = Updater.check(context)
                message = release?.let { "Available: ${it.tag}" } ?: "You have the latest version"
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                message = e.localizedMessage ?: "Check failed"
            } finally {
                busy = false
            }
        }
    }) { Text("Check for updates") }
    UpdateActions(release, apk, busy, message, showNotes = true,
        onDownload = download, onInstall = install,
    )
}

@Composable
private fun UpdateActions(
    release: Release?,
    apk: File?,
    busy: Boolean,
    message: String,
    showNotes: Boolean,
    onDownload: (Release) -> Unit,
    onInstall: (File) -> Unit,
) {
    if (message.isNotBlank()) Text(message)
    release?.let { next ->
        if (showNotes && next.notes.isNotBlank()) {
            Text(next.notes, style = MaterialTheme.typography.bodySmall)
        }
        if (apk == null) OutlinedButton(enabled = !busy, onClick = { onDownload(next) }) {
            Text("Download update")
        }
    }
    apk?.let { file ->
        Button(onClick = { onInstall(file) }) { Text("Install update") }
    }
}

@Composable
private fun DeviceSettingHeading(title: String, description: String) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = PaleBlue,
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, color = Blue, style = MaterialTheme.typography.titleSmall)
            Text(description, color = Muted, style = MaterialTheme.typography.bodySmall)
        }
    }
}
