package dev.ontime.device

import android.Manifest
import android.app.NotificationManager
import android.content.ContextWrapper
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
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

@Composable
private fun Toggle(title: String, checked: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f))
        Switch(checked, onCheckedChange = change)
    }
}

@Composable
internal fun DeviceSettings(section: String, store: dev.ontime.data.Store) {
    val context = LocalContext.current
    val prefs = remember { DevicePrefs(context) }
    var gps by remember { mutableStateOf(prefs.gps) }
    val location = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        gps = result.values.any { it }
        prefs.prefs.edit().putBoolean("gps", gps).apply()
    }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (section == "location") {
        Toggle("Save location with each punch", gps) {
            if (it) location.launch(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION))
            else {
                gps = false
                prefs.prefs.edit().putBoolean("gps", false).apply()
            }
        }
        Text("Captured coordinates are included in backups and synced to your cloud account when connected. Mock locations and fixes over 500 m accuracy are ignored.",
            style = MaterialTheme.typography.bodySmall, color = Muted)
        }
        if (section == "reminders") V7ReminderControls(store)
        if (section == "updates") UpdateControl()
    }
}

@Composable
internal fun ReminderHealthNotice(showHealthy: Boolean = false) {
    val context = LocalContext.current
    val prefs = remember(context) { DevicePrefs(context).prefs }
    val lifecycle = remember(context) {
        generateSequence(context) {
            (it as? ContextWrapper)?.baseContext?.takeIf { base -> base !== it }
        }.filterIsInstance<FragmentActivity>().firstOrNull()?.lifecycle
    }
    var refreshed by remember { mutableIntStateOf(0) }
    DisposableEffect(prefs, lifecycle) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == null || key.startsWith("enabled_")) refreshed++
        }
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) refreshed++
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        lifecycle?.addObserver(observer)
        onDispose {
            prefs.unregisterOnSharedPreferenceChangeListener(listener)
            lifecycle?.removeObserver(observer)
        }
    }
    val requestNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        refreshed++
        Reminders.schedule(context)
    }
    val state = remember(prefs, refreshed) {
        val channels = Reminder.values().filter { prefs.getBoolean("enabled_$it", it.defaultEnabled) }
            .map(Reminders::channelFor).toSet()
        val manager = context.getSystemService(NotificationManager::class.java)
        val blocked = if (manager == null) emptySet() else channels.filter { Reminders.channelBlocked(manager, it) }.toSet()
        when {
            channels.isEmpty() -> "No reminders enabled" to false
            !Reminders.appNotificationsAllowed(context) -> "Reminders are enabled, but Android notifications are off." to true
            blocked.size == channels.size -> "Android has blocked all enabled reminder channels." to true
            "urgent" in blocked -> "Android has blocked the Urgent reminders channel." to true
            "reminders" in blocked -> "Android has blocked the Attendance reminders channel." to true
            "lunch" in blocked -> "Android has blocked the Lunch reminder channel." to true
            "urgent" in channels && manager?.getNotificationChannel("urgent")?.let {
                it.sound == null || it.importance < NotificationManager.IMPORTANCE_DEFAULT
            } == true -> "Urgent reminders are silent in Android settings." to true
            "reminders" in channels && manager?.getNotificationChannel("reminders")?.let {
                it.sound == null || it.importance < NotificationManager.IMPORTANCE_DEFAULT
            } == true -> "Attendance reminders are silent in Android settings." to true
            "lunch" in channels && manager?.getNotificationChannel("lunch")?.let {
                it.sound == null || it.importance < NotificationManager.IMPORTANCE_DEFAULT
            } == true -> "Lunch reminders are silent in Android settings." to true
            else -> "Reminder notifications are allowed" to false
        }
    }
    if (!state.second && !showHealthy) return
    val canRequest = Build.VERSION.SDK_INT >= 33 &&
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = if (state.second) MaterialTheme.colorScheme.errorContainer else PaleBlue,
        contentColor = if (state.second) MaterialTheme.colorScheme.onErrorContainer else Blue,
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(state.first, style = MaterialTheme.typography.bodyMedium)
            if (state.second) {
                if (canRequest) TextButton(onClick = {
                    requestNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                }) { Text("Allow notifications") }
                TextButton(onClick = {
                    val appSettings = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                        .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                    val fallback = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        android.net.Uri.parse("package:${context.packageName}"))
                    try { context.startActivity(appSettings) }
                    catch (_: android.content.ActivityNotFoundException) { context.startActivity(fallback) }
                }) { Text("Open Android notification settings") }
            }
        }
    }
}

private const val UPDATE_CHECK_GAP_MS = 5 * 60_000L

@Composable
internal fun AvailableUpdateNotice(activity: FragmentActivity, updateRequest: Int) {
    UpdateControl(automaticActivity = activity, updateRequest = updateRequest)
}

@Composable
private fun UpdateControl(automaticActivity: FragmentActivity? = null, updateRequest: Int = 0) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var release by remember { mutableStateOf<Release?>(null) }
    var apk by remember { mutableStateOf<File?>(null) }
    var busy by remember { mutableStateOf(false) }
    var downloadsFinished by remember { mutableIntStateOf(0) }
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
                    downloadsFinished++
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
        val alertPrefs = remember(context) { UpdateAlerts.preferences(context) }
        var handledRequest by remember { mutableIntStateOf(0) }
        var displayedRequest by remember { mutableIntStateOf(0) }
        var popupTag by rememberSaveable { mutableStateOf<String?>(null) }
        var checkOnResume by remember { mutableStateOf(false) }
        var lastCheck by remember { mutableLongStateOf(-UPDATE_CHECK_GAP_MS) }
        DisposableEffect(automaticActivity) {
            val lifecycle = automaticActivity.lifecycle
            val observer = LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME) checkOnResume = true
                if (event == Lifecycle.Event.ON_PAUSE) checkOnResume = false
            }
            lifecycle.addObserver(observer)
            onDispose { lifecycle.removeObserver(observer) }
        }
        // A failed check must not interfere with attendance or discard a known release.
        LaunchedEffect(checkOnResume, updateRequest, downloadsFinished) {
            val openedFromNotification = updateRequest > handledRequest
            if (!checkOnResume || busy) return@LaunchedEffect
            val now = SystemClock.elapsedRealtime()
            if (!openedFromNotification && now - lastCheck < UPDATE_CHECK_GAP_MS) return@LaunchedEffect
            val previousCheck = lastCheck
            lastCheck = now
            var checkSucceeded = false
            try {
                val current = Updater.check(context)
                checkSucceeded = true
                if (current?.tag != release?.tag) {
                    apk = null
                    message = ""
                }
                release = current
                if (openedFromNotification && current == null) message = ""
            } catch (e: CancellationException) {
                lastCheck = previousCheck
                throw e
            } catch (_: Exception) {
                if (openedFromNotification && release == null) message = "Could not check for updates. Try again in Profile."
            }
            release?.let { UpdateAlerts.publish(context, it.tag) }
            handledRequest = handledUpdateRequest(
                handledRequest, updateRequest, checkSucceeded, knownRelease = release != null,
            )
        }
        LaunchedEffect(release?.tag, handledRequest, checkOnResume) {
            val next = release ?: return@LaunchedEffect
            if (!checkOnResume) return@LaunchedEffect
            // The OS notification can reopen the update even after choosing Later.
            val tapped = handledRequest > 0 &&
                handledRequest != displayedRequest &&
                handledRequest == updateRequest
            if (tapped || alertPrefs.getString(UpdateAlerts.POPUP_DISMISSED_TAG, null) != next.tag) {
                popupTag = next.tag
            }
            if (tapped) displayedRequest = handledRequest
        }
        val next = release?.takeUnless { it.mandatory }
        if (next != null && popupTag == next.tag && checkOnResume) {
            val close = {
                alertPrefs.edit().putString(UpdateAlerts.POPUP_DISMISSED_TAG, next.tag).apply()
                popupTag = null
            }
            AlertDialog(
                onDismissRequest = close,
                title = { Text("ON TIME update available") },
                text = { Text("Version ${next.tag.removePrefix("v")} is ready to download.") },
                confirmButton = {
                    TextButton(enabled = !busy, onClick = {
                        close()
                        if (apk == null) download(next)
                    }) { Text(if (apk == null) "Download update" else "View update") }
                },
                dismissButton = { TextButton(onClick = close) { Text("Later") } },
            )
        }
        if (next == null && message.isBlank()) return
        Surface(
            modifier = Modifier.fillMaxWidth(),
            color = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        ) {
            Column(Modifier.statusBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp)) {
                next?.let { Text("ON TIME ${it.tag} available", style = MaterialTheme.typography.titleSmall) }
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
