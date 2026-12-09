package dev.ontime.device

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Looper
import android.os.SystemClock
import androidx.core.content.ContextCompat
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

class DevicePrefs(context: Context) {
    val prefs = context.getSharedPreferences("device_preferences", Context.MODE_PRIVATE)
    val gps get() = prefs.getBoolean("gps", false)
}

private const val MAX_LOCATION_ACCURACY_METERS = 500f
private const val MAX_LOCATION_AGE_NANOS = 30_000_000_000L

internal fun usablePunchLocation(location: Location, nowElapsedNanos: Long = SystemClock.elapsedRealtimeNanos()): Boolean {
    val age = location.elapsedRealtimeNanos.takeIf { it > 0 }?.let { nowElapsedNanos - it }
    return !location.isFromMockProvider && location.accuracy.isFinite() &&
        location.accuracy in 0f..MAX_LOCATION_ACCURACY_METERS &&
        (age == null || age in 0..MAX_LOCATION_AGE_NANOS)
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
        .filter(::usablePunchLocation)
        .maxByOrNull { it.elapsedRealtimeNanos }
    if (latest != null) return latest
    val provider = providers.firstOrNull() ?: return null
    return withTimeoutOrNull(3500L) {
        suspendCancellableCoroutine { continuation ->
            val listener = object : LocationListener {
                override fun onLocationChanged(location: Location) {
                    if (continuation.isActive && usablePunchLocation(location)) continuation.resume(location)
                }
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
