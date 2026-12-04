package com.livesignalmap.mobile.data.location

import com.livesignalmap.mobile.domain.model.CampusLocationStatus
import com.livesignalmap.mobile.domain.model.LocalOnlyReason
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class CampusLocationCheckerTest {
    private val campusFix = CampusFix(55.7937676, 37.7014017, 5.0, 1_000L)

    @Test
    fun fixWellInsideCampusConfirmsLocation() {
        val result = StromynkaCampusZone.evaluate(campusFix, 2_000L)
        assertEquals(CampusLocationStatus.INSIDE, result.status)
        assertNull(result.reason)
    }

    @Test
    fun fixBeyondCampusConfirmsOutside() {
        val result = StromynkaCampusZone.evaluate(campusFix.copy(latitude = 55.7958), 2_000L)
        assertEquals(CampusLocationStatus.OUTSIDE, result.status)
        assertEquals(LocalOnlyReason.OUTSIDE_CAMPUS, result.reason)
    }

    @Test
    fun uncertaintyOverlappingBoundaryCannotConfirmLocation() {
        val nearEdge = CampusFix(55.79449, 37.70275, 12.0, 1_000L)
        val result = StromynkaCampusZone.evaluate(nearEdge, 2_000L)
        assertEquals(CampusLocationStatus.UNKNOWN, result.status)
        assertEquals(LocalOnlyReason.LOCATION_ACCURACY, result.reason)
    }

    @Test
    fun coarseFixAndStaleFixCannotConfirmLocation() {
        val inaccurate = StromynkaCampusZone.evaluate(campusFix.copy(accuracyMeters = 200.0), 2_000L)
        val stale = StromynkaCampusZone.evaluate(campusFix, 16_001L)
        assertEquals(CampusLocationStatus.UNKNOWN, inaccurate.status)
        assertEquals(LocalOnlyReason.LOCATION_ACCURACY, inaccurate.reason)
        assertEquals(CampusLocationStatus.UNKNOWN, stale.status)
        assertEquals(LocalOnlyReason.LOCATION_STALE, stale.reason)
    }

    @Test
    fun missingPrecisePermissionDoesNotRequestFix() = runTest {
        val checker = ForegroundCampusLocationChecker(
            unavailableReason = { LocalOnlyReason.LOCATION_PERMISSION },
            requestFix = { error("Запрос координат недопустим") },
            elapsedMillis = { 2_000L }
        )
        val result = checker.check()
        assertEquals(CampusLocationStatus.UNKNOWN, result.status)
        assertEquals(LocalOnlyReason.LOCATION_PERMISSION, result.reason)
    }

    @Test
    fun timeoutReleasesLocationRequest() = runTest {
        var released = false
        val checker = ForegroundCampusLocationChecker(
            unavailableReason = { null },
            requestFix = {
                try {
                    awaitCancellation()
                } finally {
                    released = true
                }
            },
            elapsedMillis = { 2_000L },
            timeoutMillis = 100L
        )

        assertEquals(LocalOnlyReason.LOCATION_TIMEOUT, checker.check().reason)
        assertTrue(released)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun cancellationReleasesRequestAndDoesNotReturnUnknownResult() = runTest {
        var released = false
        val checker = ForegroundCampusLocationChecker(
            unavailableReason = { null },
            requestFix = {
                try {
                    awaitCancellation()
                } finally {
                    released = true
                }
            },
            elapsedMillis = { 2_000L }
        )

        val attempt = async { checker.check() }
        runCurrent()
        attempt.cancelAndJoin()
        assertTrue(attempt.isCancelled)
        assertTrue(released)
    }
}
