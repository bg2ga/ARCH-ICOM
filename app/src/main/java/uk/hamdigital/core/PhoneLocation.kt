package uk.hamdigital.core

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.CancellationSignal
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import java.util.concurrent.atomic.AtomicBoolean

/** Phone GNSS/network location used for APRS position reports. */
object PhoneLocation {
    data class Fix(val latitude: Double, val longitude: Double, val accuracyMeters: Float?, val timeMs: Long)

    fun hasPermission(ctx: Context): Boolean =
        ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    fun hasPrecisePermission(ctx: Context): Boolean =
        ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission")
    fun lastKnown(ctx: Context, maxAgeMs: Long = 5 * 60_000L): Fix? {
        if (!hasPermission(ctx)) return null
        val manager = ctx.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return null
        val cutoff = System.currentTimeMillis() - maxAgeMs
        val locations = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
            .mapNotNull { provider -> runCatching { manager.getLastKnownLocation(provider) }.getOrNull() }
            .filter { it.time >= cutoff }
        return locations.maxByOrNull { it.time }?.toFix()
    }

    /** Ask for one fresh fix. The callback is always posted on the main thread. */
    @SuppressLint("MissingPermission")
    fun current(ctx: Context, callback: (Fix?) -> Unit) {
        val manager = ctx.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
        if (!hasPermission(ctx) || manager == null) {
            callback(null)
            return
        }
        val delivered = AtomicBoolean(false)
        val main = Handler(Looper.getMainLooper())
        val signals = mutableListOf<CancellationSignal>()
        fun finish(fix: Fix?) {
            if (delivered.compareAndSet(false, true)) {
                signals.forEach { runCatching { it.cancel() } }
                main.post { callback(fix) }
            }
        }
        val providers = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
            .filter { LocationManagerCompat.hasProvider(manager, it) && runCatching { manager.isProviderEnabled(it) }.getOrDefault(false) }
        if (providers.isEmpty()) {
            finish(lastKnown(ctx))
            return
        }
        providers.forEach { provider ->
            val signal = CancellationSignal()
            signals += signal
            runCatching {
                LocationManagerCompat.getCurrentLocation(
                    manager,
                    provider,
                    signal,
                    ContextCompat.getMainExecutor(ctx),
                ) { location -> location?.let { finish(it.toFix()) } }
            }.onFailure { /* try the other provider */ }
        }
        main.postDelayed({ if (!delivered.get()) finish(lastKnown(ctx)) }, 15_000L)
    }

    private fun Location.toFix() = Fix(latitude, longitude, if (hasAccuracy()) accuracy else null, time)
}