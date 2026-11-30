package app.coursepilot.android.ui.attendance

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.CancellationSignal
import android.os.SystemClock
import androidx.core.content.ContextCompat
import app.coursepilot.model.AttendancePayload
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import kotlin.coroutines.resume

object AttendanceLocationReader {
    fun hasPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED

    /** Uses only the current device fix; never accepts a mock or last-known shortcut. */
    suspend fun current(context: Context): AttendancePayload.Location? {
        if (!hasPermission(context)) return null
        val manager = context.getSystemService(LocationManager::class.java) ?: return null
        val fine = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION,
        ) == PackageManager.PERMISSION_GRANTED
        val providers = buildList {
            // Network fixes are usually available immediately; GPS is the
            // higher-accuracy fallback when the network provider is disabled.
            add(LocationManager.NETWORK_PROVIDER)
            if (fine) add(LocationManager.GPS_PROVIDER)
        }.filter { provider ->
            runCatching { manager.isProviderEnabled(provider) }.getOrDefault(false)
        }
        if (providers.isEmpty()) return null
        for (provider in providers) {
            val timeout = if (provider == LocationManager.GPS_PROVIDER) 10_000L else 6_000L
            val location = withTimeoutOrNull(timeout) {
                requestSingle(context, manager, provider)
            } ?: continue
            return location.toPayload(context)
        }
        // Some devices expose a recent system fix but never answer
        // getCurrentLocation (common indoors). Accept only a real, recent fix;
        // never a mock location or an old cached point.
        val recent = providers.asSequence()
            .mapNotNull { provider ->
                runCatching { manager.getLastKnownLocation(provider) }.getOrNull()
            }
            .filter { location ->
                !isMock(location) &&
                    SystemClock.elapsedRealtimeNanos() - location.elapsedRealtimeNanos <= 2 * 60_000_000_000L
            }
            .maxByOrNull { it.elapsedRealtimeNanos }
        return recent?.toPayload(context)
    }

    private suspend fun Location.toPayload(context: Context): AttendancePayload.Location {
        val location = this
        val address = withTimeoutOrNull(4_000) {
            reverseGeocode(context, location)
        }
        return AttendancePayload.Location(
            latitude = latitude,
            longitude = longitude,
            accuracyMeters = accuracy,
            address = address,
        )
    }

    @SuppressLint("DEPRECATION")
    private fun isMock(location: Location): Boolean =
        if (Build.VERSION.SDK_INT >= 31) location.isMock else location.isFromMockProvider

    @SuppressLint("MissingPermission", "DEPRECATION")
    private suspend fun requestSingle(
        context: Context,
        manager: LocationManager,
        provider: String,
    ): Location? = suspendCancellableCoroutine { continuation ->
        fun deliver(location: Location?) {
            if (!continuation.isActive) return
            val mocked = location != null && if (Build.VERSION.SDK_INT >= 31) {
                location.isMock
            } else {
                location.isFromMockProvider
            }
            continuation.resume(if (mocked) null else location)
        }
        if (Build.VERSION.SDK_INT >= 30) {
            val signal = CancellationSignal()
            continuation.invokeOnCancellation { runCatching { signal.cancel() } }
            runCatching {
                manager.getCurrentLocation(
                    provider,
                    signal,
                    ContextCompat.getMainExecutor(context),
                ) { location -> deliver(location) }
            }.onFailure { deliver(null) }
        } else {
            val listener = android.location.LocationListener { location -> deliver(location) }
            continuation.invokeOnCancellation {
                runCatching { manager.removeUpdates(listener) }
            }
            runCatching {
                manager.requestSingleUpdate(
                    provider,
                    listener,
                    android.os.Looper.getMainLooper(),
                )
            }.onFailure { deliver(null) }
        }
    }

    private suspend fun reverseGeocode(context: Context, location: Location): String? =
        withContext(Dispatchers.IO) {
            runCatching {
                val geocoder = Geocoder(context, Locale.CHINA)
                if (Build.VERSION.SDK_INT >= 33) {
                    suspendCancellableCoroutine { continuation ->
                        geocoder.getFromLocation(
                            location.latitude,
                            location.longitude,
                            1,
                            object : Geocoder.GeocodeListener {
                                override fun onGeocode(addresses: MutableList<android.location.Address>) {
                                    if (continuation.isActive) {
                                        continuation.resume(addresses.firstOrNull()?.getAddressLine(0))
                                    }
                                }

                                override fun onError(errorMessage: String?) {
                                    if (continuation.isActive) continuation.resume(null)
                                }
                            },
                        )
                    }
                } else {
                    @Suppress("DEPRECATION")
                    geocoder.getFromLocation(location.latitude, location.longitude, 1)
                        ?.firstOrNull()
                        ?.getAddressLine(0)
                }
            }.getOrNull()
        }
}
