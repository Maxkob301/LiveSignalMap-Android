package com.livesignalmap.mobile.ui.measurement

import androidx.lifecycle.viewModelScope
import com.livesignalmap.mobile.data.local.dao.FakeMeasurementDao
import com.livesignalmap.mobile.data.network.FakeNetworkMonitor
import com.livesignalmap.mobile.data.network.MeasurementMetadataObservation
import com.livesignalmap.mobile.data.repository.MeasurementRepository
import com.livesignalmap.mobile.data.speedtest.FakeSpeedTestService
import com.livesignalmap.mobile.domain.exception.MeasurementRateLimitedException
import com.livesignalmap.mobile.domain.model.MeasurementMetadata
import com.livesignalmap.mobile.domain.model.SpeedTestResult
import com.livesignalmap.mobile.domain.service.SpeedTestService
import com.livesignalmap.mobile.domain.service.MeasurementMetadataSource
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import com.livesignalmap.mobile.domain.model.NetworkState
import com.livesignalmap.mobile.domain.model.NetworkTransport
import java.time.Duration
import java.time.Instant

@OptIn(ExperimentalCoroutinesApi::class)
class MeasurementViewModelTest {

    private val testDispatcher = StandardTestDispatcher()

    private lateinit var repository: MeasurementRepository
    private lateinit var networkMonitor: FakeNetworkMonitor
    private lateinit var metadataSource: FakeMetadataSource
    private lateinit var viewModel: MeasurementViewModel

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)

        repository = MeasurementRepository(
            FakeMeasurementDao()
        )

        networkMonitor = FakeNetworkMonitor()
        metadataSource = FakeMetadataSource()

        viewModel = MeasurementViewModel(
            repository = repository,
            speedTestService = FakeSpeedTestService(),
            networkMonitor = networkMonitor,
            metadataSource = metadataSource
        )
    }

    @After
    fun tearDown() {
        viewModel.viewModelScope.cancel()
        Dispatchers.resetMain()
    }

    @Test
    fun initialStateIsIdle() {
        assertEquals(
            SpeedTestState.Idle,
            viewModel.speedTestState.value
        )
    }

    @Test
    fun startMeasurementChangesStateToRunning() = runTest {
        viewModel.startMeasurement()

        assertEquals(
            SpeedTestState.Running,
            viewModel.speedTestState.value
        )
    }

    @Test
    fun successfulMeasurementReturnsCorrectResult() = runTest {
        viewModel.startMeasurement()

        runCurrent()
        advanceTimeBy(5_000)
        runCurrent()

        val state = viewModel.speedTestState.value

        assertTrue(state is SpeedTestState.Success)

        val result = (state as SpeedTestState.Success).result.speedTest

        assertEquals(85.4, result.downloadMbps, 0.001)
        assertEquals(32.7, result.uploadMbps, 0.001)
        assertEquals(
            18.0,
            requireNotNull(result.latencyMs),
            0.001
        )
    }

    @Test
    fun failedMeasurementChangesStateToError() = runTest {
        viewModel.viewModelScope.cancel()

        viewModel = MeasurementViewModel(
            repository = repository,
            speedTestService = FakeSpeedTestService(
                shouldFail = true
            ),
            networkMonitor = networkMonitor,
            metadataSource = metadataSource
        )

        viewModel.startMeasurement()

        runCurrent()
        advanceTimeBy(5_000)
        runCurrent()

        val state = viewModel.speedTestState.value

        assertTrue(state is SpeedTestState.Error)

        assertEquals(
            "Не удалось выполнить измерение",
            (state as SpeedTestState.Error).message
        )
    }

    @Test
    fun rateLimitRoundsWaitingTimeUpAndAllowsManualRestart() = runTest {
        viewModel.viewModelScope.cancel()
        val deadlineMillis = testScheduler.currentTime + 1_250
        val expected = SpeedTestResult(downloadMbps = 10.0, uploadMbps = 5.0, latencyMs = null)
        var callCount = 0
        viewModel = MeasurementViewModel(
            repository = repository,
            speedTestService = object : SpeedTestService {
                override suspend fun measure(): SpeedTestResult {
                    callCount++
                    val remainingMillis = deadlineMillis - testScheduler.currentTime
                    if (remainingMillis > 0) {
                        throw MeasurementRateLimitedException(Duration.ofMillis(remainingMillis))
                    }
                    return expected
                }
            },
            networkMonitor = networkMonitor,
            metadataSource = metadataSource
        )

        viewModel.startMeasurement()
        runCurrent()
        assertEquals(
            "Слишком много запросов. Повторите измерение через 2 сек.",
            (viewModel.speedTestState.value as SpeedTestState.Error).message
        )

        advanceTimeBy(1_250)
        runCurrent()
        assertEquals(1, callCount)
        viewModel.startMeasurement()
        runCurrent()
        assertEquals(2, callCount)
        assertEquals(expected, (viewModel.speedTestState.value as SpeedTestState.Success).result.speedTest)
    }

    @Test
    fun rateLimitWithoutWaitingTimeAsksUserToTryLater() = runTest {
        viewModel.viewModelScope.cancel()
        viewModel = MeasurementViewModel(
            repository = repository,
            speedTestService = object : SpeedTestService {
                override suspend fun measure(): SpeedTestResult {
                    throw MeasurementRateLimitedException(null)
                }
            },
            networkMonitor = networkMonitor,
            metadataSource = metadataSource
        )

        viewModel.startMeasurement()
        runCurrent()
        assertEquals(
            "Слишком много запросов. Попробуйте выполнить измерение позже.",
            (viewModel.speedTestState.value as SpeedTestState.Error).message
        )
    }

    @Test
    fun cancelledMeasurementReturnsToIdle() = runTest {
        viewModel.startMeasurement()

        runCurrent()

        viewModel.cancelMeasurement()

        runCurrent()

        assertEquals(
            SpeedTestState.Idle,
            viewModel.speedTestState.value
        )
    }

    @Test
    fun immediateCancellationReturnsToIdle() = runTest {
        viewModel.startMeasurement()
        viewModel.cancelMeasurement()

        runCurrent()

        assertEquals(
            SpeedTestState.Idle,
            viewModel.speedTestState.value
        )
    }

    private class CountingSpeedTestService : SpeedTestService {

        private val delegate = FakeSpeedTestService()

        var callCount = 0
            private set

        override suspend fun measure(): SpeedTestResult {
            callCount++
            return delegate.measure()
        }
    }

    @Test
    fun duplicateStartDoesNotLaunchSecondMeasurement() = runTest {
        viewModel.viewModelScope.cancel()

        val countingService = CountingSpeedTestService()

        viewModel = MeasurementViewModel(
            repository = repository,
            speedTestService = countingService,
            networkMonitor = networkMonitor,
            metadataSource = metadataSource
        )

        viewModel.startMeasurement()
        viewModel.startMeasurement()

        runCurrent()

        assertEquals(1, countingService.callCount)

        assertEquals(
            SpeedTestState.Running,
            viewModel.speedTestState.value
        )

        advanceTimeBy(5_000)
        runCurrent()

        assertTrue(
            viewModel.speedTestState.value is SpeedTestState.Success
        )

        assertEquals(1, countingService.callCount)
    }

    @Test
    fun measurementCanBeRestartedAfterCompletion() = runTest {
        viewModel.viewModelScope.cancel()

        val countingService = CountingSpeedTestService()

        viewModel = MeasurementViewModel(
            repository = repository,
            speedTestService = countingService,
            networkMonitor = networkMonitor,
            metadataSource = metadataSource
        )

        viewModel.startMeasurement()

        runCurrent()
        advanceTimeBy(5_000)
        runCurrent()

        assertTrue(
            viewModel.speedTestState.value is SpeedTestState.Success
        )

        assertEquals(1, countingService.callCount)

        viewModel.startMeasurement()

        runCurrent()

        assertEquals(
            SpeedTestState.Running,
            viewModel.speedTestState.value
        )

        assertEquals(2, countingService.callCount)

        advanceTimeBy(5_000)
        runCurrent()

        assertTrue(
            viewModel.speedTestState.value is SpeedTestState.Success
        )

        assertEquals(2, countingService.callCount)
    }

    @Test
    fun restartIsBlockedUntilCancellationCompletes() = runTest {
        viewModel.viewModelScope.cancel()

        val countingService = CountingSpeedTestService()

        viewModel = MeasurementViewModel(
            repository = repository,
            speedTestService = countingService,
            networkMonitor = networkMonitor,
            metadataSource = metadataSource
        )

        viewModel.startMeasurement()

        runCurrent()

        assertEquals(1, countingService.callCount)

        viewModel.cancelMeasurement()
        viewModel.startMeasurement()

        assertEquals(1, countingService.callCount)

        runCurrent()

        assertEquals(
            SpeedTestState.Idle,
            viewModel.speedTestState.value
        )

        viewModel.startMeasurement()

        runCurrent()

        assertEquals(2, countingService.callCount)

        assertEquals(
            SpeedTestState.Running,
            viewModel.speedTestState.value
        )

        advanceTimeBy(5_000)
        runCurrent()

        assertTrue(
            viewModel.speedTestState.value is SpeedTestState.Success
        )
    }
    @Test
    fun measurementIsRejectedWhenVpnIsActive() = runTest {
        val countingService =
            recreateViewModelWithCountingService()

        networkMonitor.updateState(
            networkMonitor.networkState.value.copy(
                isVpnActive = true
            )
        )

        viewModel.startMeasurement()

        runCurrent()

        assertMeasurementRejected(
            countingService = countingService,
            expectedMessage =
                "Отключите VPN перед измерением скорости"
        )
    }

    @Test
    fun measurementIsRejectedWhenNetworkIsDisconnected() = runTest {
        val countingService =
            recreateViewModelWithCountingService()

        networkMonitor.updateState(
            NetworkState.DISCONNECTED
        )

        viewModel.startMeasurement()

        runCurrent()

        assertMeasurementRejected(
            countingService = countingService,
            expectedMessage =
                "Отсутствует сетевое подключение"
        )
    }

    @Test
    fun measurementIsRejectedWhenNetworkIsUnknown() = runTest {
        val countingService =
            recreateViewModelWithCountingService()

        networkMonitor.updateState(
            NetworkState.UNKNOWN
        )

        viewModel.startMeasurement()

        runCurrent()

        assertMeasurementRejected(
            countingService = countingService,
            expectedMessage =
                "Не удалось определить состояние сети. Попробуйте ещё раз"
        )
    }

    @Test
    fun measurementIsRejectedWhenTransportIsUnsupported() = runTest {
        val countingService =
            recreateViewModelWithCountingService()

        networkMonitor.updateState(
            networkMonitor.networkState.value.copy(
                transport = NetworkTransport.ETHERNET
            )
        )

        viewModel.startMeasurement()

        runCurrent()

        assertMeasurementRejected(
            countingService = countingService,
            expectedMessage =
                "Подключитесь к Wi-Fi или мобильной сети"
        )
    }

    @Test
    fun measurementIsRejectedWhenInternetIsNotValidated() = runTest {
        val countingService =
            recreateViewModelWithCountingService()

        networkMonitor.updateState(
            networkMonitor.networkState.value.copy(
                isValidated = false
            )
        )

        viewModel.startMeasurement()

        runCurrent()

        assertMeasurementRejected(
            countingService = countingService,
            expectedMessage =
                "Нет подтверждённого доступа к интернету"
        )
    }

    @Test
    fun measurementIsAllowedOnValidCellularNetwork() = runTest {
        val countingService =
            recreateViewModelWithCountingService()

        networkMonitor.updateState(
            networkMonitor.networkState.value.copy(
                transport = NetworkTransport.CELLULAR
            )
        )

        viewModel.startMeasurement()

        runCurrent()

        assertEquals(1, countingService.callCount)

        assertEquals(
            SpeedTestState.Running,
            viewModel.speedTestState.value
        )

        advanceTimeBy(5_000)
        runCurrent()

        assertTrue(
            viewModel.speedTestState.value is SpeedTestState.Success
        )

        assertEquals(1, countingService.callCount)
    }

    @Test
    fun measurementCanStartAfterVpnIsDisabled() = runTest {
        val countingService =
            recreateViewModelWithCountingService()

        networkMonitor.updateState(
            networkMonitor.networkState.value.copy(
                isVpnActive = true
            )
        )

        viewModel.startMeasurement()

        runCurrent()

        assertMeasurementRejected(
            countingService = countingService,
            expectedMessage =
                "Отключите VPN перед измерением скорости"
        )

        networkMonitor.updateState(
            networkMonitor.networkState.value.copy(
                isVpnActive = false
            )
        )

        viewModel.startMeasurement()

        runCurrent()

        assertEquals(1, countingService.callCount)

        assertEquals(
            SpeedTestState.Running,
            viewModel.speedTestState.value
        )

        advanceTimeBy(5_000)
        runCurrent()

        assertTrue(
            viewModel.speedTestState.value is SpeedTestState.Success
        )

        assertEquals(1, countingService.callCount)
    }

    @Test
    fun measurementCanStartAfterNetworkIsRestored() = runTest {
        val countingService =
            recreateViewModelWithCountingService()

        val validNetworkState =
            networkMonitor.networkState.value

        networkMonitor.updateState(
            NetworkState.DISCONNECTED
        )

        viewModel.startMeasurement()

        runCurrent()

        assertMeasurementRejected(
            countingService = countingService,
            expectedMessage =
                "Отсутствует сетевое подключение"
        )

        networkMonitor.updateState(validNetworkState)

        viewModel.startMeasurement()

        runCurrent()

        assertEquals(1, countingService.callCount)

        assertEquals(
            SpeedTestState.Running,
            viewModel.speedTestState.value
        )

        advanceTimeBy(5_000)
        runCurrent()

        assertTrue(
            viewModel.speedTestState.value is SpeedTestState.Success
        )

        assertEquals(1, countingService.callCount)
    }

    @Test
    fun measurementIsRejectedWhenInitialSourcesAreInconsistent() = runTest {
        val countingService =
            recreateViewModelWithCountingService()

        networkMonitor.setSnapshotOverride(
            networkMonitor.networkState.value.copy(
                networkId = 102L
            )
        )

        viewModel.startMeasurement()

        runCurrent()

        assertNetworkChangedError()

        assertEquals(0, countingService.callCount)
    }

    @Test
    fun measurementShowsVpnErrorWhenObservedStateIsOutdated() = runTest {
        val countingService =
            recreateViewModelWithCountingService()

        networkMonitor.setSnapshotOverride(
            networkMonitor.networkState.value.copy(
                isVpnActive = true
            )
        )

        viewModel.startMeasurement()

        runCurrent()

        assertMeasurementRejected(
            countingService,
            "Отключите VPN перед измерением скорости"
        )
    }

    @Test
    fun measurementIsRejectedWhenNetworkChangesDuringInitialCapture() = runTest {
        val countingService =
            recreateViewModelWithCountingService()

        var snapshotRequestCount = 0

        networkMonitor.onSnapshotRequested = {
            snapshotRequestCount++

            if (snapshotRequestCount == 2) {
                networkMonitor.updateState(
                    NetworkState.DISCONNECTED
                )
            }
        }

        viewModel.startMeasurement()

        runCurrent()

        assertNetworkChangedError()

        assertEquals(0, countingService.callCount)
        assertEquals(2, snapshotRequestCount)
    }

    @Test
    fun measurementFailsWhenNetworkTransportChanges() = runTest {
        val countingService =
            recreateViewModelWithCountingService()

        viewModel.startMeasurement()

        runCurrent()

        assertTrue(
            viewModel.speedTestState.value is SpeedTestState.Running
        )

        advanceTimeBy(1_000L)

        networkMonitor.updateState(
            networkMonitor.networkState.value.copy(
                networkId = 102L,
                transport = NetworkTransport.CELLULAR
            )
        )

        runCurrent()

        assertNetworkChangedError()

        advanceTimeBy(10_000L)

        runCurrent()

        assertNetworkChangedError()

        assertEquals(1, countingService.callCount)
    }

    @Test
    fun measurementFailsWhenVpnBecomesActive() = runTest {
        viewModel.startMeasurement()

        runCurrent()

        assertTrue(
            viewModel.speedTestState.value is SpeedTestState.Running
        )

        networkMonitor.updateState(
            networkMonitor.networkState.value.copy(
                isVpnActive = true
            )
        )

        runCurrent()

        assertNetworkChangedError()
    }

    @Test
    fun measurementFailsWhenNetworkDisconnects() = runTest {
        viewModel.startMeasurement()

        runCurrent()

        assertTrue(
            viewModel.speedTestState.value is SpeedTestState.Running
        )

        networkMonitor.updateState(
            NetworkState.DISCONNECTED
        )

        runCurrent()

        assertNetworkChangedError()
    }

    @Test
    fun measurementFailsWhenNetworkDisconnectsAndRecovers() = runTest {
        val initialState =
            networkMonitor.networkState.value

        viewModel.startMeasurement()

        runCurrent()

        assertTrue(
            viewModel.speedTestState.value is SpeedTestState.Running
        )

        networkMonitor.updateState(
            NetworkState.DISCONNECTED
        )

        networkMonitor.updateState(initialState)

        runCurrent()

        assertNetworkChangedError()

        assertEquals(
            initialState.revision + 2L,
            networkMonitor.networkState.value.revision
        )
    }

    @Test
    fun measurementFailsWhenFinalSnapshotIsInconsistent() = runTest {
        viewModel.startMeasurement()

        runCurrent()

        assertTrue(
            viewModel.speedTestState.value is SpeedTestState.Running
        )

        networkMonitor.setSnapshotOverride(
            NetworkState.DISCONNECTED
        )

        runCurrent()

        assertTrue(
            viewModel.speedTestState.value is SpeedTestState.Running
        )

        advanceTimeBy(5_000L)

        runCurrent()

        assertNetworkChangedError()
    }

    @Test
    fun measurementSucceedsWhenNetworkStateIsRepeated() = runTest {
        val initialState =
            networkMonitor.networkState.value

        viewModel.startMeasurement()

        runCurrent()

        networkMonitor.updateState(
            initialState.copy()
        )

        runCurrent()

        assertTrue(
            viewModel.speedTestState.value is SpeedTestState.Running
        )

        advanceTimeBy(5_000L)

        runCurrent()

        assertTrue(
            viewModel.speedTestState.value is SpeedTestState.Success
        )

        assertEquals(
            initialState,
            networkMonitor.networkState.value
        )
    }

    @Test
    fun measurementCanRestartAfterNetworkChange() = runTest {
        val countingService =
            recreateViewModelWithCountingService()

        val initialState =
            networkMonitor.networkState.value

        viewModel.startMeasurement()

        runCurrent()

        networkMonitor.updateState(
            NetworkState.DISCONNECTED
        )

        runCurrent()

        assertNetworkChangedError()

        assertEquals(1, countingService.callCount)

        networkMonitor.updateState(initialState)

        viewModel.startMeasurement()

        runCurrent()

        assertTrue(
            viewModel.speedTestState.value is SpeedTestState.Running
        )

        assertEquals(2, countingService.callCount)

        advanceTimeBy(5_000L)

        runCurrent()

        assertTrue(
            viewModel.speedTestState.value is SpeedTestState.Success
        )
    }

    @Test
    fun completedMeasurementIsNotInvalidatedByLaterNetworkChange() = runTest {
        viewModel.startMeasurement()

        runCurrent()

        advanceTimeBy(5_000L)

        runCurrent()

        val completedState =
            viewModel.speedTestState.value

        assertTrue(
            completedState is SpeedTestState.Success
        )

        networkMonitor.updateState(
            NetworkState.DISCONNECTED
        )

        runCurrent()

        assertEquals(
            completedState,
            viewModel.speedTestState.value
        )
    }

    @Test
    fun wifiMeasurementKeepsMetadataPrecisionStartTimeAndAuditorium() = runTest {
        val expected = SpeedTestResult(85.41234567, 32.7654321, 18.123456)
        val startedAt = Instant.parse("2026-12-04T10:00:00.123456Z")
        val initialSnapshotReady = CompletableDeferred<Unit>()
        val completedSpeedTest = CompletableDeferred<SpeedTestResult>()
        var currentTime = startedAt.minusSeconds(1)
        metadataSource.prepare = {
            initialSnapshotReady.await()
            it.recordWifi("AA:BB:CC:DD:EE:FF", -65)
        }
        recreateViewModel(now = { currentTime }) { completedSpeedTest.await() }

        viewModel.startMeasurement(auditoriumId = 42L)
        assertEquals(0, metadataSource.verifications)
        currentTime = startedAt
        initialSnapshotReady.complete(Unit)
        runCurrent()
        viewModel.startMeasurement(auditoriumId = 99L)
        currentTime = startedAt.plusSeconds(5)
        metadataSource.observation.recordWifi("aa:bb:cc:dd:ee:ff", -75)
        completedSpeedTest.complete(expected)
        runCurrent()

        val result = (viewModel.speedTestState.value as SpeedTestState.Success).result
        assertSame(expected, result.speedTest)
        assertEquals(NetworkTransport.WIFI, result.transport)
        assertEquals(MeasurementMetadata(bssid = "aa:bb:cc:dd:ee:ff", rssi = -65), result.metadata)
        assertEquals(42L, result.auditoriumId)
        assertEquals(startedAt, result.startedAt)
        assertEquals(1, metadataSource.verifications)
        assertEquals(1, metadataSource.closedSessions)
    }

    @Test
    fun mobileMeasurementUsesOperatorOfActiveDataSubscription() = runTest {
        networkMonitor.updateState(networkMonitor.getCurrentState().copy(transport = NetworkTransport.CELLULAR))
        metadataSource.prepare = { it.recordMobile(7, "MTS") }
        recreateViewModel { SpeedTestResult(50.0, 10.0, null) }

        viewModel.startMeasurement()
        runCurrent()

        val result = (viewModel.speedTestState.value as SpeedTestState.Success).result
        assertEquals(NetworkTransport.CELLULAR, result.transport)
        assertEquals(MeasurementMetadata(operator = "MTS"), result.metadata)
        assertNull(result.auditoriumId)
        assertNull(result.speedTest.latencyMs)
        assertEquals(1, metadataSource.closedSessions)
    }

    @Test
    fun unavailableMetadataStillAllowsMeasurement() = runTest {
        metadataSource.prepare = { it.recordWifi("02:00:00:00:00:00", -127) }
        recreateViewModel { SpeedTestResult(50.0, 10.0, null) }

        viewModel.startMeasurement()
        runCurrent()

        val result = (viewModel.speedTestState.value as SpeedTestState.Success).result
        assertEquals(NetworkTransport.WIFI, result.transport)
        assertEquals(MeasurementMetadata(), result.metadata)
    }

    @Test
    fun changedBssidOnSameNetworkInvalidatesMeasurement() = runTest {
        metadataSource.prepare = { it.recordWifi("aa:bb:cc:dd:ee:01", -65) }
        recreateViewModel {
            metadataSource.observation.recordWifi("aa:bb:cc:dd:ee:02", -62)
            SpeedTestResult(50.0, 10.0, null)
        }

        viewModel.startMeasurement()
        runCurrent()

        assertNetworkChangedError()
        assertEquals(1, metadataSource.closedSessions)
    }

    @Test
    fun observedRoamingBackToOriginalBssidInvalidatesMeasurement() = runTest {
        metadataSource.prepare = { it.recordWifi("aa:bb:cc:dd:ee:01", -65) }
        recreateViewModel {
            metadataSource.observation.recordWifi("aa:bb:cc:dd:ee:02", -62)
            metadataSource.observation.recordWifi("aa:bb:cc:dd:ee:01", -70)
            SpeedTestResult(50.0, 10.0, null)
        }

        viewModel.startMeasurement()
        runCurrent()

        assertNetworkChangedError()
        assertEquals(1, metadataSource.closedSessions)
    }

    @Test
    fun switchedDataSubscriptionWithSameOperatorInvalidatesMeasurement() = runTest {
        networkMonitor.updateState(networkMonitor.getCurrentState().copy(transport = NetworkTransport.CELLULAR))
        metadataSource.prepare = { it.recordMobile(1, "MTS") }
        recreateViewModel {
            metadataSource.observation.recordMobile(2, "MTS")
            SpeedTestResult(50.0, 10.0, null)
        }

        viewModel.startMeasurement()
        runCurrent()

        assertNetworkChangedError()
    }

    @Test
    fun changedOperatorOnSameSubscriptionInvalidatesMeasurement() = runTest {
        networkMonitor.updateState(networkMonitor.getCurrentState().copy(transport = NetworkTransport.CELLULAR))
        metadataSource.prepare = { it.recordMobile(1, "MTS") }
        recreateViewModel {
            metadataSource.observation.recordMobile(1, "Beeline")
            SpeedTestResult(50.0, 10.0, null)
        }

        viewModel.startMeasurement()
        runCurrent()

        assertNetworkChangedError()
    }

    @Test
    fun cancellationDuringMetadataPreparationClosesSessionBeforeSpeedTest() = runTest {
        val pendingSnapshot = CompletableDeferred<Unit>()
        metadataSource.prepare = { pendingSnapshot.await() }
        var measured = false
        recreateViewModel {
            measured = true
            SpeedTestResult(50.0, 10.0, null)
        }

        viewModel.startMeasurement()
        viewModel.cancelMeasurement()
        runCurrent()

        assertEquals(SpeedTestState.Idle, viewModel.speedTestState.value)
        assertFalse(measured)
        assertEquals(0, metadataSource.verifications)
        assertEquals(1, metadataSource.closedSessions)
    }

    @Test
    fun cancellationDuringSpeedTestClosesSessionWithoutVerification() = runTest {
        val pendingResult = CompletableDeferred<SpeedTestResult>()
        recreateViewModel { pendingResult.await() }

        viewModel.startMeasurement()
        viewModel.cancelMeasurement()
        runCurrent()

        assertEquals(SpeedTestState.Idle, viewModel.speedTestState.value)
        assertEquals(0, metadataSource.verifications)
        assertEquals(1, metadataSource.closedSessions)
    }

    @Test
    fun cancellationDuringFinalSnapshotClosesSessionWithoutPublishingResult() = runTest {
        val pendingSnapshot = CompletableDeferred<Unit>()
        metadataSource.beforeVerification = { pendingSnapshot.await() }
        recreateViewModel { SpeedTestResult(50.0, 10.0, null) }

        viewModel.startMeasurement()
        runCurrent()
        assertEquals(1, metadataSource.verifications)
        viewModel.cancelMeasurement()
        runCurrent()

        assertEquals(SpeedTestState.Idle, viewModel.speedTestState.value)
        assertEquals(1, metadataSource.closedSessions)
    }

    private class FakeMetadataSource : MeasurementMetadataSource {
        var prepare: suspend (MeasurementMetadataObservation) -> Unit = {}
        var beforeVerification: suspend () -> Unit = {}
        lateinit var observation: MeasurementMetadataObservation
        var closedSessions = 0
        var verifications = 0

        override suspend fun <T> withSession(
            network: NetworkState,
            operation: suspend (MeasurementMetadataSource.Session) -> T
        ): T {
            val currentObservation = MeasurementMetadataObservation()
            observation = currentObservation
            try {
                prepare(currentObservation)
                currentObservation.captureInitial()
                return operation {
                    verifications++
                    beforeVerification()
                    currentObservation.verify()
                }
            } finally {
                closedSessions++
            }
        }
    }

    private fun recreateViewModel(
        now: () -> Instant = { Instant.EPOCH },
        performSpeedTest: suspend () -> SpeedTestResult
    ) {
        viewModel.viewModelScope.cancel()
        viewModel = MeasurementViewModel(
            repository = repository,
            speedTestService = object : SpeedTestService {
                override suspend fun measure(): SpeedTestResult = performSpeedTest()
            },
            networkMonitor = networkMonitor,
            metadataSource = metadataSource,
            now = now
        )
    }

    private fun assertNetworkChangedError() {
        val state = viewModel.speedTestState.value

        assertTrue(state is SpeedTestState.Error)

        assertEquals(
            "Сетевое подключение изменилось. " +
                    "Попробуйте выполнить измерение ещё раз",
            (state as SpeedTestState.Error).message
        )
    }

    private fun recreateViewModelWithCountingService():
            CountingSpeedTestService {

        viewModel.viewModelScope.cancel()

        val countingService = CountingSpeedTestService()

        viewModel = MeasurementViewModel(
            repository = repository,
            speedTestService = countingService,
            networkMonitor = networkMonitor,
            metadataSource = metadataSource
        )

        return countingService
    }

    private fun assertMeasurementRejected(
        countingService: CountingSpeedTestService,
        expectedMessage: String
    ) {
        val state = viewModel.speedTestState.value

        assertTrue(state is SpeedTestState.Error)

        assertEquals(
            expectedMessage,
            (state as SpeedTestState.Error).message
        )

        assertEquals(0, countingService.callCount)
    }
}
