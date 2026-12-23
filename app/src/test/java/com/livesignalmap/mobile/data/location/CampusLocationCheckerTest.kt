package com.livesignalmap.mobile.data.location

import com.livesignalmap.mobile.domain.model.CampusLocationStatus
import com.livesignalmap.mobile.domain.model.LocalOnlyReason
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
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
        assertEquals(LocalOnlyReason.LOCATION_NEAR_BOUNDARY, result.reason)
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
            sources = { error("Запрос координат недопустим") },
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
            sources = { listOf(sourceThatWaits("gps") { released = true }) },
            elapsedMillis = { testScheduler.currentTime },
            timeoutMillis = 100L
        )

        assertEquals(LocalOnlyReason.LOCATION_TIMEOUT, checker.check().reason)
        assertTrue(released)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun cancellationReleasesRequestAndDoesNotReturnUnknownResult() = runTest {
        val released = mutableSetOf<String>()
        val checker = ForegroundCampusLocationChecker(
            unavailableReason = { null },
            sources = {
                listOf("gps", "network", "fused").map { provider ->
                    sourceThatWaits(provider) { released.add(provider) }
                }
            },
            elapsedMillis = { 2_000L }
        )

        val attempt = async { checker.check() }
        runCurrent()
        attempt.cancelAndJoin()
        assertTrue(attempt.isCancelled)
        assertEquals(setOf("gps", "network", "fused"), released)
    }

    @Test
    fun networkCanConfirmWithoutGpsAndUnavailableSourceDoesNotBlockIt() = runTest {
        val result = check(
            source("fused", flowOf(failure(LocalOnlyReason.LOCATION_PROVIDER_UNAVAILABLE))),
            source("network", flowOf(fix(campusFix)))
        )
        assertEquals(CampusLocationStatus.INSIDE, result.status)
    }

    @Test
    fun noProvidersIsDifferentFromMissingCoordinates() = runTest {
        assertEquals(LocalOnlyReason.LOCATION_PROVIDER_UNAVAILABLE, check().reason)
        val source = source("gps", flowOf(failure(LocalOnlyReason.LOCATION_NO_COORDINATES)))
        assertEquals(LocalOnlyReason.LOCATION_NO_COORDINATES, check(source).reason)
    }

    @Test
    fun oneProviderCanImproveItsFirstUnusableFix() = runTest {
        val updates = flowOf(
            failure(LocalOnlyReason.LOCATION_NO_COORDINATES),
            fix(campusFix.copy(accuracyMeters = 200.0)),
            fix(campusFix)
        )
        assertEquals(CampusLocationStatus.INSIDE, check(source("gps", updates)).status)
    }

    @Test
    fun freshOutsideAndInsideFromDifferentProvidersAlwaysConflict() = runTest {
        val outside = campusFix.copy(latitude = 55.7958)
        for ((gps, network) in listOf(campusFix to outside, outside to campusFix)) {
            val result = check(
                source("gps", flowOf(fix(gps))),
                source("network", flow {
                    delay(10)
                    emit(fix(network))
                })
            )
            assertEquals(CampusLocationStatus.UNKNOWN, result.status)
            assertEquals(LocalOnlyReason.LOCATION_CONFLICT, result.reason)
        }
    }

    @Test
    fun newestAgreeingFixDeterminesValidity() = runTest {
        val result = check(
            source("gps", flowOf(fix(campusFix.copy(accuracyMeters = 2.0)))),
            source("network", flowOf(fix(campusFix.copy(elapsedMillis = 1_500))))
        )
        assertEquals(CampusLocationStatus.INSIDE, result.at(16_001).status)
        assertEquals(LocalOnlyReason.LOCATION_STALE, result.at(16_501).reason)
    }

    @Test
    fun silentProviderIsCancelledAtTheSharedDeadlineWithoutDiscardingValidFix() = runTest {
        var released = false
        val result = check(
            source("gps", flowOf(fix(campusFix))),
            sourceThatWaits("fused") { released = true }
        )
        assertEquals(CampusLocationStatus.INSIDE, result.status)
        assertTrue(released)
        assertEquals(100L, testScheduler.currentTime)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun lateCallbacksAreIgnoredAfterTimeoutAndDoNotAffectNextAttempt() = runTest {
        val callbacks = mutableListOf<(CampusLocationUpdate) -> Unit>()
        var registrationsReleased = 0
        val source = CampusLocationSource("gps") { report ->
            campusLocationCallbacks(report) { publish, _ ->
                callbacks.add(publish)
                val cleanup: () -> Unit = { registrationsReleased++ }
                cleanup
            }
        }
        val first = async { check(source) }
        runCurrent()
        assertEquals(LocalOnlyReason.LOCATION_TIMEOUT, first.await().reason)
        assertEquals(1, registrationsReleased)

        val second = async { check(source) }
        runCurrent()
        callbacks[0](fix(campusFix.copy(latitude = 55.7958)))
        runCurrent()
        assertFalse(second.isCompleted)
        callbacks[1](fix(campusFix))
        assertEquals(CampusLocationStatus.INSIDE, second.await().status)
        assertEquals(2, registrationsReleased)
    }

    @Test
    fun silentProvidersOnlyWaitTwoSecondsAfterFirstValidFix() = runTest {
        val gps = ControlledSource("gps")
        val network = ControlledSource("network")
        val fused = ControlledSource("fused")
        val attempt = async { checker(gps.source, network.source, fused.source).check() }
        runCurrent()
        advanceTimeBy(600)
        gps.publish(fix(campusFix))
        runCurrent()
        advanceTimeBy(1_999)
        runCurrent()
        assertFalse(attempt.isCompleted)
        advanceTimeBy(1)
        assertEquals(CampusLocationStatus.INSIDE, attempt.await().status)
        assertEquals(2_600L, testScheduler.currentTime)
        assertEquals(listOf(1, 1, 1), listOf(gps.releases, network.releases, fused.releases))
    }

    @Test
    fun allProvidersAgreeAndFinishWithoutWaitingForGrace() = runTest {
        val gps = ControlledSource("gps")
        val network = ControlledSource("network")
        val fused = ControlledSource("fused")
        val attempt = async { checker(gps.source, network.source, fused.source).check() }
        runCurrent()
        gps.publish(fix(campusFix))
        advanceTimeBy(55)
        network.publish(fix(campusFix))
        fused.publish(fix(campusFix))
        assertEquals(CampusLocationStatus.INSIDE, attempt.await().status)
        assertEquals(55L, testScheduler.currentTime)
    }

    @Test
    fun unusableFixesWaitForTheFullBudget() = runTest {
        val gps = ControlledSource("gps")
        val attempt = async { checker(gps.source).check() }
        runCurrent()
        gps.publish(fix(campusFix.copy(accuracyMeters = 200.0)))
        assertEquals(LocalOnlyReason.LOCATION_ACCURACY, attempt.await().reason)
        assertEquals(10_000L, testScheduler.currentTime)
        assertEquals(1, gps.releases)
    }

    @Test
    fun newerFixIsSelectedWithoutRestartingGrace() = runTest {
        val gps = ControlledSource("gps")
        val network = ControlledSource("network")
        val attempt = async { checker(gps.source, network.source).check() }
        runCurrent()
        gps.publish(fix(campusFix))
        advanceTimeBy(1_000)
        gps.publish(fix(campusFix.copy(elapsedMillis = 2_500, accuracyMeters = 10.0)))
        val result = attempt.await()
        assertEquals(2_000L, testScheduler.currentTime)
        assertEquals(CampusLocationStatus.INSIDE, result.at(17_500).status)
        assertEquals(LocalOnlyReason.LOCATION_STALE, result.at(17_501).reason)
    }

    @Test
    fun conflictingFixJustBeforeGraceDeadlineIsRetained() = runTest {
        val gps = ControlledSource("gps")
        val network = ControlledSource("network")
        val attempt = async { checker(gps.source, network.source).check() }
        runCurrent()
        gps.publish(fix(campusFix))
        advanceTimeBy(1_999)
        network.publish(fix(campusFix.copy(latitude = 55.7958)))
        assertEquals(LocalOnlyReason.LOCATION_CONFLICT, attempt.await().reason)
        assertEquals(1_999L, testScheduler.currentTime)
    }

    @Test
    fun alreadyAdmittedConflictWinsOverAllSourcesBeingReady() = runTest {
        val gps = ControlledSource("gps")
        val network = ControlledSource("network")
        val attempt = async { checker(gps.source, network.source).check() }
        runCurrent()
        gps.publish(fix(campusFix))
        network.publish(fix(campusFix))
        // Submit both updates before letting the waiting coroutine run.
        network.publish(fix(campusFix.copy(latitude = 55.7958, elapsedMillis = 1_001)))
        assertEquals(LocalOnlyReason.LOCATION_CONFLICT, attempt.await().reason)
        assertEquals(1, gps.releases)
        assertEquals(1, network.releases)
    }

    @Test
    fun callbackAtOverallDeadlineCannotChangeAnAlreadyAdmittedResult() = runTest {
        val gps = ControlledSource("gps")
        val network = ControlledSource("network")
        val attempt = async { checker(gps.source, network.source).check() }
        runCurrent()
        advanceTimeBy(9_000)
        gps.publish(fix(campusFix.copy(elapsedMillis = 10_000)))
        advanceTimeBy(1_000)
        network.publish(fix(campusFix.copy(latitude = 55.7958, elapsedMillis = 11_000)))
        assertEquals(CampusLocationStatus.INSIDE, attempt.await().status)
        assertEquals(10_000L, testScheduler.currentTime)
    }

    @Test
    fun expiredFixAtGraceDeadlineKeepsCollectingWithinOriginalBudget() = runTest {
        val gps = ControlledSource("gps")
        val network = ControlledSource("network")
        val attempt = async { checker(gps.source, network.source, nowOffset = 15_000).check() }
        runCurrent()
        gps.publish(fix(campusFix))
        advanceTimeBy(2_000)
        runCurrent()
        assertFalse(attempt.isCompleted)
        advanceTimeBy(3_000)
        network.publish(fix(campusFix.copy(elapsedMillis = 19_999)))
        assertEquals(CampusLocationStatus.INSIDE, attempt.await().status)
        assertEquals(10_000L, testScheduler.currentTime)
    }

    @Test
    fun cancellationReleasesRegisteredCallbacksAndIgnoresLaterUpdates() = runTest {
        val gps = ControlledSource("gps")
        val network = ControlledSource("network")
        val attempt = async { checker(gps.source, network.source).check() }
        runCurrent()
        gps.publish(fix(campusFix))
        attempt.cancelAndJoin()
        network.publish(fix(campusFix.copy(latitude = 55.7958)))
        assertTrue(attempt.isCancelled)
        assertEquals(1, gps.releases)
        assertEquals(1, network.releases)
    }

    private suspend fun TestScope.check(vararg sources: CampusLocationSource) =
        checker(*sources, timeoutMillis = 100L).check()

    private fun TestScope.checker(
        vararg sources: CampusLocationSource,
        timeoutMillis: Long = 10_000L,
        nowOffset: Long = 2_000L
    ) = ForegroundCampusLocationChecker(
        { null }, { sources.toList() }, { nowOffset + testScheduler.currentTime }, timeoutMillis
    )

    private fun source(provider: String, updates: Flow<CampusLocationUpdate>) =
        CampusLocationSource(provider) { report -> updates.collect { report(it) } }

    private fun fix(fix: CampusFix) = CampusLocationUpdate.Fix(fix)

    private fun failure(reason: LocalOnlyReason) = CampusLocationUpdate.Failure(reason)

    private fun sourceThatWaits(provider: String, cleanup: () -> Unit) =
        source(provider, flow {
            try {
                awaitCancellation()
            } finally {
                cleanup()
            }
        })

    private class ControlledSource(provider: String) {
        lateinit var publish: (CampusLocationUpdate) -> Unit
            private set
        var releases = 0
            private set
        val source = CampusLocationSource(provider) { report ->
            campusLocationCallbacks(report) { callback, _ ->
                publish = callback
                val cleanup: () -> Unit = { releases++ }
                cleanup
            }
        }
    }
}
