package dev.ontime.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import dev.ontime.device.AnnouncementPush
import dev.ontime.device.Reminders

/** Gate normal app access, but not the verified required-update screen. */
@Composable
internal fun NotificationPermissionGate(activity: FragmentActivity): Boolean {
    val preferences = remember(activity) { activity.getSharedPreferences("notification_gate", 0) }
    var requested by remember(preferences) { mutableStateOf(preferences.getBoolean("requested", false)) }
    var allowed by remember(activity) { mutableStateOf(Reminders.appNotificationsAllowed(activity)) }
    var canRequest by remember(activity) { mutableStateOf(false) }
    var settingsUnavailable by remember(activity) { mutableStateOf(false) }
    val showSettings = { settingsUnavailable = !openNotificationSettings(activity) }
    val refresh = {
        allowed = Reminders.appNotificationsAllowed(activity)
        canRequest = Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(activity, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED &&
            (!requested || ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.POST_NOTIFICATIONS))
    }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { refresh() }
    DisposableEffect(activity, requested) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) refresh()
        }
        activity.lifecycle.addObserver(observer)
        refresh()
        onDispose { activity.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(allowed) {
        if (allowed) {
            Reminders.schedule(activity)
            AnnouncementPush.register(activity)
        }
    }
    if (allowed) return true

    Surface(Modifier.fillMaxSize(), color = Paper) {
        Column(
            Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        ) {
            Column(Modifier.widthIn(max = 480.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                BrandHeader()
                ScreenHeading("Notifications required", "Turn on ON TIME notifications to use the app and receive punch reminders.")
                if (canRequest) {
                    Button(
                        modifier = Modifier.fillMaxWidth(),
                        onClick = {
                            requested = true
                            preferences.edit().putBoolean("requested", true).apply()
                            request.launch(Manifest.permission.POST_NOTIFICATIONS)
                        },
                    ) { Text("Allow notifications") }
                }
                if (canRequest) {
                    OutlinedButton(onClick = showSettings, modifier = Modifier.fillMaxWidth()) {
                        Text("Open notification settings")
                    }
                } else {
                    Button(onClick = showSettings, modifier = Modifier.fillMaxWidth()) {
                        Text("Open notification settings")
                    }
                }
                if (settingsUnavailable) Text("Open Android Settings → Apps → ON TIME → Notifications and allow notifications. If your device policy blocks this setting, contact your administrator.")
            }
        }
    }
    return false
}

private fun openNotificationSettings(activity: FragmentActivity): Boolean {
    val packageUri = Uri.fromParts("package", activity.packageName, null)
    val intents = listOf(
        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, activity.packageName),
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, packageUri),
    )
    return intents.any { intent ->
        try {
            activity.startActivity(intent)
            true
        } catch (_: android.content.ActivityNotFoundException) {
            false
        } catch (_: SecurityException) {
            false
        }
    }
}
