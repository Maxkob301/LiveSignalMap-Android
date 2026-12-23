package com.livesignalmap.mobile.data.location

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.CancellationSignal
import android.os.SystemClock
import androidx.core.content.ContextCompat
import androidx.core.location.LocationListenerCompat
import androidx.core.location.LocationManagerCompat
import androidx.core.location.LocationRequestCompat
import com.livesignalmap.mobile.domain.model.LocalOnlyReason
import com.livesignalmap.mobile.domain.service.CampusLocationChecker
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal class AndroidCampusLocationChecker(context: Context) : CampusLocationChecker {
    private val context = context.applicationContext
    private val manager = this.context.getSystemService(LocationManager::class.java)
    private val executor = ContextCompat.getMainExecutor(this.context)
    private val diagnostics = campusLocationDiagnostics()
    private val checker = ForegroundCampusLocationChecker(
        unavailableReason = ::unavailableReason,
        sources = ::sources,
        elapsedMillis = SystemClock::elapsedRealtime,
        diagnostics = diagnostics
    )

    override suspend fun check() = checker.check()

    private fun unavailableReason(): LocalOnlyReason? {
        if (context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return LocalOnlyReason.LOCATION_PERMISSION
        }
        val locationManager = manager ?: return LocalOnlyReason.LOCATION_PROVIDER_UNAVAILABLE
        return try {
            if (LocationManagerCompat.isLocationEnabled(locationManager)) null else LocalOnlyReason.LOCATION_DISABLED
        } catch (_: SecurityException) {
            LocalOnlyReason.LOCATION_PERMISSION
        }
    }

    private fun sources(): List<CampusLocationSource> {
        val locationManager = manager ?: return emptyList()
        val providers = buildList {
            add(LocationManager.GPS_PROVIDER)
            add(LocationManager.NETWORK_PROVIDER)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) add(LocationManager.FUSED_PROVIDER)
        }
        return providers.mapNotNull { provider ->
            val enabled = try {
                locationManager.isProviderEnabled(provider)
            } catch (_: IllegalArgumentException) {
                false
            } catch (_: SecurityException) {
                false
            }
            diagnostics?.provider(provider, enabled)
            if (enabled) {
                CampusLocationSource(provider) { report -> providerUpdates(locationManager, provider, report) }
            } else {
                null
            }
        }
    }

    private suspend fun providerUpdates(
        manager: LocationManager,
        provider: String,
        report: (CampusLocationUpdate) -> Unit
    ) {
        try {
            currentLocation(manager, provider, report)
            currentCoroutineContext().ensureActive()
            if (manager.isProviderEnabled(provider)) {
                locationUpdates(manager, provider, report)
            } else {
                report(providerUnavailable)
            }
        } catch (_: IllegalArgumentException) {
            report(providerUnavailable)
        } catch (_: SecurityException) {
            report(providerUnavailable)
        }
    }

    @SuppressLint("MissingPermission")
    private suspend fun currentLocation(
        manager: LocationManager,
        provider: String,
        report: (CampusLocationUpdate) -> Unit
    ) = campusLocationCallbacks(report) { publish, finish ->
        val cancellation = CancellationSignal()
        LocationManagerCompat.getCurrentLocation(manager, provider, cancellation, executor) { location ->
            publish(location.toUpdate())
            finish()
        }
        val cleanup: () -> Unit = { cancellation.cancel() }
        cleanup
    }

    @SuppressLint("MissingPermission")
    private suspend fun locationUpdates(
        manager: LocationManager,
        provider: String,
        report: (CampusLocationUpdate) -> Unit
    ) = campusLocationCallbacks(report) { publish, finish ->
        val listener = object : LocationListenerCompat {
            override fun onLocationChanged(location: Location) = publish(location.toUpdate())

            override fun onProviderDisabled(provider: String) {
                publish(providerUnavailable)
                finish()
            }
        }
        val request = LocationRequestCompat.Builder(1_000L).setMinUpdateIntervalMillis(1_000L).build()
        LocationManagerCompat.requestLocationUpdates(manager, provider, request, executor, listener)
        val cleanup: () -> Unit = { LocationManagerCompat.removeUpdates(manager, listener) }
        cleanup
    }

    private fun Location?.toUpdate(): CampusLocationUpdate {
        if (this == null) return CampusLocationUpdate.Failure(LocalOnlyReason.LOCATION_NO_COORDINATES)
        return CampusLocationUpdate.Fix(
            CampusFix(
                latitude, longitude, if (hasAccuracy()) accuracy.toDouble() else Double.NaN,
                elapsedRealtimeNanos / 1_000_000L
            )
        )
    }

    private companion object {
        val providerUnavailable = CampusLocationUpdate.Failure(LocalOnlyReason.LOCATION_PROVIDER_UNAVAILABLE)
    }
}

internal suspend fun campusLocationCallbacks(
    report: (CampusLocationUpdate) -> Unit,
    register: (report: (CampusLocationUpdate) -> Unit, finish: () -> Unit) -> (() -> Unit)
) {
    currentCoroutineContext().ensureActive()
    val finished = CompletableDeferred<Unit>()
    val cleanup = register(
        { update -> if (!finished.isCompleted) report(update) },
        { finished.complete(Unit) }
    )
    try {
        finished.await()
    } finally {
        finished.complete(Unit)
        cleanup()
    }
}
