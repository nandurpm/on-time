package dev.ontime.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.os.PersistableBundle
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import com.google.firebase.FirebaseApp
import com.google.firebase.messaging.FirebaseMessaging

/** Only rendered by the isolated, explicitly opted-in signed test build. */
@Composable
internal fun FirebaseTestDeviceEntry() {
    var open by remember { mutableStateOf(false) }
    TextButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth()) {
        Text("Test push on this phone")
    }
    if (open) FirebaseTestDeviceDialog(onClose = { open = false })
}

@Composable
private fun FirebaseTestDeviceDialog(onClose: () -> Unit) {
    val context = LocalContext.current
    var retry by remember { mutableStateOf(0) }
    var token by remember { mutableStateOf<String?>(null) }
    var status by remember { mutableStateOf("Registering this phone with Firebase…") }
    DisposableEffect(context, retry) {
        var active = true
        token = null
        status = "Registering this phone with Firebase…"
        try {
            if (FirebaseApp.getApps(context).isEmpty()) {
                status = "Firebase configuration is unavailable in this build."
            } else {
                FirebaseMessaging.getInstance().token.addOnCompleteListener { task ->
                    if (active) {
                        token = if (task.isSuccessful) task.result?.takeIf { it.isNotBlank() } else null
                        status = when {
                            token != null -> "Device registered. Copy the device ID into Firebase Console → Send test message. Do not post it publicly."
                            task.exception?.message?.contains("AUTHENTICATION_FAILED") == true ->
                                "Firebase rejected registration (AUTHENTICATION_FAILED). This phone cannot receive the test yet."
                            else -> "Registration failed. Check the internet connection and Google Play services, then try again."
                        }
                    }
                }
            }
        } catch (_: IllegalStateException) {
            status = "Firebase could not start in this build."
        }
        onDispose { active = false }
    }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Firebase test device") },
        text = {
            Column { Text(status) }
        },
        confirmButton = {
            val id = token
            if (id != null) {
                TextButton(onClick = {
                    val clip = ClipData.newPlainText("ON TIME private test device ID", id)
                    clip.description.extras = PersistableBundle().apply {
                        putBoolean("android.content.extra.IS_SENSITIVE", true)
                    }
                    context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(clip)
                    onClose()
                }) { Text("Copy device ID") }
            } else if (!status.startsWith("Registering")) {
                TextButton(onClick = { retry += 1 }) { Text("Try again") }
            }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("Close") } },
        properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
    )
}
