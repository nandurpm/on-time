package dev.ontime.device

import android.Manifest
import android.app.AlertDialog
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Looper
import android.os.SystemClock
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

class DevicePrefs(context: Context) {
    val prefs = context.getSharedPreferences("device_preferences", Context.MODE_PRIVATE)
    val biometric get() = prefs.getBoolean("biometric", true)
    val gps get() = prefs.getBoolean("gps", false)
    val manual get() = prefs.getBoolean("manual", true)
}

fun verifyPunch(activity: FragmentActivity, enabled: Boolean, onResult: (Boolean, String) -> Unit) {
    if (!enabled) {
        onResult(true, "Manual punch")
        return
    }
    val strength = BiometricManager.Authenticators.BIOMETRIC_WEAK
    if (BiometricManager.from(activity).canAuthenticate(strength) != BiometricManager.BIOMETRIC_SUCCESS) {
        if (!DevicePrefs(activity).manual) {
            onResult(false, "Device biometrics unavailable. Review your verification settings.")
            return
        }
        AlertDialog.Builder(activity).setTitle("Use manual punch?")
            .setMessage("Device biometrics are unavailable. You enabled manual fallback on this phone.")
            .setPositiveButton("Punch manually") { _, _ -> onResult(true, "Manual punch") }
            .setNegativeButton("Cancel") { _, _ -> onResult(false, "Cancelled") }
            .setOnCancelListener { onResult(false, "Cancelled") }.show()
        return
    }
    val callback = object : BiometricPrompt.AuthenticationCallback() {
        override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = onResult(true, "Device verified")
        override fun onAuthenticationError(errorCode: Int, errString: CharSequence) = onResult(false, errString.toString())
    }
    BiometricPrompt(activity, ContextCompat.getMainExecutor(activity), callback).authenticate(
        BiometricPrompt.PromptInfo.Builder().setTitle("Verify attendance punch")
            .setSubtitle("Authenticate on this phone").setAllowedAuthenticators(strength)
            .setNegativeButtonText("Cancel").build()
    )
}

@Suppress("MissingPermission", "DEPRECATION")
suspend fun captureLocation(context: Context): Location? {
    if (!DevicePrefs(context).gps) return null
    val fine = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
    val coarse = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
    if (!fine && !coarse) return null
    val manager = context.getSystemService(LocationManager::class.java) ?: return null
    val providers = listOfNotNull(LocationManager.GPS_PROVIDER.takeIf { fine }, LocationManager.NETWORK_PROVIDER)
        .filter { runCatching { manager.isProviderEnabled(it) }.getOrDefault(false) }
    val latest = providers.mapNotNull { runCatching { manager.getLastKnownLocation(it) }.getOrNull() }
        .maxByOrNull { it.elapsedRealtimeNanos }
    if (latest != null && SystemClock.elapsedRealtimeNanos() - latest.elapsedRealtimeNanos in 0..30_000_000_000L) return latest
    val provider = providers.firstOrNull() ?: return null
    return withTimeoutOrNull(3500L) {
        suspendCancellableCoroutine { continuation ->
            val listener = object : LocationListener {
                override fun onLocationChanged(location: Location) { if (continuation.isActive) continuation.resume(location) }
                override fun onProviderEnabled(provider: String) {}
                override fun onProviderDisabled(provider: String) { if (continuation.isActive) continuation.resume(null) }
                override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
            }
            runCatching { manager.requestSingleUpdate(provider, listener, Looper.getMainLooper()) }
                .onFailure { if (continuation.isActive) continuation.resume(null) }
            continuation.invokeOnCancellation { runCatching { manager.removeUpdates(listener) } }
        }
    }
}
