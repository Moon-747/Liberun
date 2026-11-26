package dev.locationlab

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.location.LocationManager
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.core.location.LocationCompat
import androidx.core.location.LocationManagerCompat
import androidx.core.os.CancellationSignal
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withTimeoutOrNull

@SuppressLint("MissingPermission")
@Suppress("DEPRECATION")
internal suspend fun currentDevicePoint(context: Context): Point? {
    val manager = context.getSystemService(LocationManager::class.java)
        ?: error("系统定位服务不可用")
    check(LocationManagerCompat.isLocationEnabled(manager)) { "请先开启系统定位服务" }
    val providers = listOf("fused", LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
        .filter { it in manager.allProviders && manager.isProviderEnabled(it) }
    if (providers.isEmpty()) return null
    val results = Channel<Location?>(providers.size)
    val signals = providers.map { CancellationSignal() }
    return try {
        providers.zip(signals).forEach { (provider, signal) ->
            try {
                LocationManagerCompat.getCurrentLocation(manager, provider, signal, ContextCompat.getMainExecutor(context)) {
                    results.trySend(it)
                }
            } catch (error: RuntimeException) {
                Log.d("LocationLabMap", "Location provider unavailable: $provider", error)
                results.trySend(null)
            }
        }
        withTimeoutOrNull(12_000) {
            repeat(providers.size) {
                val fix = results.receive()
                if (fix != null && !LocationCompat.isMock(fix)) {
                    return@withTimeoutOrNull Point(fix.latitude, fix.longitude)
                }
            }
            null
        }
    } finally {
        signals.forEach { it.cancel() }
        results.close()
    }
}
