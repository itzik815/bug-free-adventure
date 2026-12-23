package app.myvibe.data

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.os.CancellationSignal
import android.os.SystemClock
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import app.myvibe.domain.Place
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import kotlin.coroutines.resume

/** One coarse fix when asked. No GPS, no tracking, no Google Play Services. */
class LocationSource(private val context: Context) {
    private val manager = context.getSystemService(LocationManager::class.java)

    fun granted() = has(Manifest.permission.ACCESS_COARSE_LOCATION)
    fun grantedInBackground() = granted() && has(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
    private fun has(p: String) = ContextCompat.checkSelfPermission(context, p) == PackageManager.PERMISSION_GRANTED

    fun enabled() = LocationManagerCompat.isLocationEnabled(manager)

    suspend fun current(): Place? = withContext(Dispatchers.IO) {
        if (!granted() || !enabled()) return@withContext null
        val l = fix() ?: return@withContext null
        Place.rounded(l.latitude, l.longitude, name(l))
    }

    @SuppressLint("MissingPermission")
    private suspend fun fix(): Location? {
        val providers = listOf("fused", LocationManager.NETWORK_PROVIDER, LocationManager.PASSIVE_PROVIDER)
            .filter { it in manager.allProviders }
        val last = providers.mapNotNull { runCatching { manager.getLastKnownLocation(it) }.getOrNull() }
            .maxByOrNull { it.elapsedRealtimeNanos }
        val age = last?.let { (SystemClock.elapsedRealtimeNanos() - it.elapsedRealtimeNanos) / 60_000_000_000 }
        if (last != null && age!! < 30) return last
        for (p in providers.filter { it != LocationManager.PASSIVE_PROVIDER && runCatching { manager.isProviderEnabled(it) }.getOrDefault(false) }) {
            withTimeoutOrNull(8_000) { request(p) }?.let { return it }
        }
        return last
    }

    @SuppressLint("MissingPermission")
    private suspend fun request(provider: String): Location? = suspendCancellableCoroutine { k ->
        val signal = CancellationSignal()
        k.invokeOnCancellation { signal.cancel() }
        runCatching {
            LocationManagerCompat.getCurrentLocation(manager, provider, signal, ContextCompat.getMainExecutor(context)) { if (k.isActive) k.resume(it) }
        }.onFailure { if (k.isActive) k.resume(null) }
    }

    @Suppress("DEPRECATION") // The callback version needs API 33; this already runs off the main thread.
    private fun name(l: Location): String = runCatching {
        Geocoder(context, Locale.forLanguageTag("he")).getFromLocation(l.latitude, l.longitude, 1)?.firstOrNull()
            ?.let { it.locality ?: it.subAdminArea ?: it.adminArea }
    }.getOrNull().orEmpty()
}
