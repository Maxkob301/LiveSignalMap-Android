package com.livesignalmap.mobile.data.location

import android.Manifest
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import androidx.core.location.LocationManagerCompat
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.livesignalmap.mobile.BuildConfig
import com.livesignalmap.mobile.MainActivity
import com.livesignalmap.mobile.domain.model.CampusLocationStatus
import com.livesignalmap.mobile.domain.model.LocalOnlyReason
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AndroidCampusLocationCheckerTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val manager = context.getSystemService(LocationManager::class.java)

    @Test
    fun missingPermissionReturnsImmediately() = runBlocking {
        requireIsolatedFixture("permissions")
        val result = withTimeout(1_000) { AndroidCampusLocationChecker(context).check() }
        assertEquals(LocalOnlyReason.LOCATION_PERMISSION, result.reason)
    }

    @Suppress("DEPRECATION")
    @Test
    fun mockProvidersExerciseCampusBoundaryAccuracyAndCancellation() = runBlocking {
        requireIsolatedFixture("coordinates")
        val automation = instrumentation.uiAutomation
        val providers = mutableListOf<String>()
        val initiallyEnabled = LocationManagerCompat.isLocationEnabled(manager)
        try {
            automation.grantRuntimePermission(context.packageName, Manifest.permission.ACCESS_COARSE_LOCATION)
            automation.grantRuntimePermission(context.packageName, Manifest.permission.ACCESS_FINE_LOCATION)
            shell("cmd location set-location-enabled false")
            val checker = AndroidCampusLocationChecker(context)
            assertEquals(
                LocalOnlyReason.LOCATION_DISABLED,
                withTimeout(1_000) { checker.check() }.reason
            )
            shell("cmd location set-location-enabled true")
            ActivityScenario.launch(MainActivity::class.java).use { verifyCoordinates(checker, providers) }
        } finally {
            providers.asReversed().forEach(manager::removeTestProvider)
            shell("appops set ${context.packageName} android:mock_location default")
            shell("cmd location set-location-enabled $initiallyEnabled")
        }
    }

    @Suppress("DEPRECATION")
    private suspend fun verifyCoordinates(checker: AndroidCampusLocationChecker, providers: MutableList<String>) =
        coroutineScope {
            shell("appops set ${context.packageName} android:mock_location allow")
            val originals = manager.allProviders
            val supported = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER) +
                if (Build.VERSION.SDK_INT >= 31) listOf(LocationManager.FUSED_PROVIDER) else emptyList()
            for (provider in supported.filter { it in originals }) {
                manager.addTestProvider(provider, false, false, false, false, false, false, false, 1, 1)
                providers += provider
                manager.setTestProviderEnabled(provider, true)
            }
            assertTrue(LocationManager.GPS_PROVIDER in providers)

            val cases = listOf(
                Sample(55.7937676, 37.7014017, 5f, CampusLocationStatus.INSIDE, null),
                Sample(55.793290, 37.702490, 5f, CampusLocationStatus.UNKNOWN, LocalOnlyReason.LOCATION_NEAR_BOUNDARY),
                Sample(55.7934454, 37.7032932, 5f, CampusLocationStatus.UNKNOWN, LocalOnlyReason.LOCATION_NEAR_BOUNDARY),
                Sample(55.7958, 37.7014017, 5f, CampusLocationStatus.OUTSIDE, LocalOnlyReason.OUTSIDE_CAMPUS),
                Sample(55.7937676, 37.7014017, 50f, CampusLocationStatus.UNKNOWN, LocalOnlyReason.LOCATION_ACCURACY)
            )
            val cancelled = async { checker.check() }
            delay(100)
            cancelled.cancelAndJoin()
            assertTrue(cancelled.isCancelled)
            cases.forEach { sample ->
                // Update the provider cache before the one-shot request and keep publishing while it runs.
                publish(providers, sample)
                val attempt = async { checker.check() }
                withTimeout(13_000) {
                    while (!attempt.isCompleted) {
                        publish(providers, sample)
                        delay(200)
                    }
                }
                val result = attempt.await()
                assertEquals(result.reason.toString(), sample.status, result.status)
                assertEquals(sample.reason, result.reason)
            }
        }

    private fun publish(providers: List<String>, sample: Sample) {
        for (provider in providers) {
            manager.setTestProviderLocation(provider, Location(provider).apply {
                latitude = sample.latitude
                longitude = sample.longitude
                accuracy = sample.accuracy
                time = System.currentTimeMillis()
                elapsedRealtimeNanos = SystemClock.elapsedRealtimeNanos()
            })
        }
    }

    private fun requireIsolatedFixture(fixture: String) {
        assumeTrue(BuildConfig.APPLICATION_ID.endsWith(".localtests"))
        assumeTrue(BuildConfig.LIVE_SIGNAL_MAP_BASE_URL.endsWith(".invalid/"))
        assumeTrue(InstrumentationRegistry.getArguments().getString("campusLocationFixture") == fixture)
    }

    private fun shell(command: String) =
        ParcelFileDescriptor.AutoCloseInputStream(instrumentation.uiAutomation.executeShellCommand(command))
            .bufferedReader().use { it.readText() }

    private data class Sample(
        val latitude: Double,
        val longitude: Double,
        val accuracy: Float,
        val status: CampusLocationStatus,
        val reason: LocalOnlyReason?
    )
}
