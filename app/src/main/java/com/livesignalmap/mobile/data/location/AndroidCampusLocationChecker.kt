package com.livesignalmap.mobile.data.location

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import android.os.CancellationSignal
import android.os.SystemClock
import androidx.core.location.LocationManagerCompat
import com.livesignalmap.mobile.domain.model.LocalOnlyReason
import com.livesignalmap.mobile.domain.service.CampusLocationChecker
import kotlinx.coroutines.suspendCancellableCoroutine
import java.util.concurrent.Executor
import kotlin.coroutines.resume

internal class AndroidCampusLocationChecker(context: Context) : CampusLocationChecker {
    private val context = context.applicationContext
    private val manager = this.context.getSystemService(LocationManager::class.java)
    private val checker = ForegroundCampusLocationChecker(
        unavailableReason = ::unavailableReason,
        requestFix = ::requestFix,
        elapsedMillis = SystemClock::elapsedRealtime
    )

    override suspend fun check() = checker.check()

    private fun unavailableReason(): LocalOnlyReason? {
        if (context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return LocalOnlyReason.LOCATION_PERMISSION
        }
        val locationManager = manager ?: return LocalOnlyReason.LOCATION_UNAVAILABLE
        return try {
            when {
                !LocationManagerCompat.isLocationEnabled(locationManager) -> LocalOnlyReason.LOCATION_DISABLED
                !locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER) -> LocalOnlyReason.LOCATION_UNAVAILABLE
                else -> null
            }
        } catch (_: SecurityException) {
            LocalOnlyReason.LOCATION_PERMISSION
        }
    }

    @SuppressLint("MissingPermission") // Разрешение проверяется до запроса; его отзыв обрабатывается ниже.
    private suspend fun requestFix(): CampusFix? = suspendCancellableCoroutine { continuation ->
        val locationManager = requireNotNull(manager)
        val cancellation = CancellationSignal()
        continuation.invokeOnCancellation { cancellation.cancel() }
        try {
            LocationManagerCompat.getCurrentLocation(
                locationManager,
                LocationManager.GPS_PROVIDER,
                cancellation,
                Executor { it.run() }
            ) { location ->
                val fix = location?.takeIf { it.hasAccuracy() }?.let {
                    CampusFix(it.latitude, it.longitude, it.accuracy.toDouble(), it.elapsedRealtimeNanos / 1_000_000L)
                }
                continuation.resume(fix)
            }
        } catch (_: SecurityException) {
            continuation.resume(null)
        } catch (_: IllegalArgumentException) {
            continuation.resume(null)
        }
    }
}
