package com.livesignalmap.mobile.ui.measurement

import androidx.lifecycle.viewModelScope
import com.livesignalmap.mobile.data.AppMode
import com.livesignalmap.mobile.data.AppModeStore
import com.livesignalmap.mobile.data.MLabConsentStore
import com.livesignalmap.mobile.data.MLabMeasurementQuota
import com.livesignalmap.mobile.data.local.dao.FakeMeasurementDao
import com.livesignalmap.mobile.data.network.FakeNetworkMonitor
import com.livesignalmap.mobile.data.network.MeasurementMetadataObservation
import com.livesignalmap.mobile.data.repository.MeasurementRepository
import com.livesignalmap.mobile.data.speedtest.FakeSpeedTestService
import com.livesignalmap.mobile.domain.exception.MeasurementRateLimitedException
import com.livesignalmap.mobile.domain.model.MeasurementMetadata
import com.livesignalmap.mobile.domain.model.CampusLocationCheck
import com.livesignalmap.mobile.domain.model.CampusLocationStatus
import com.livesignalmap.mobile.domain.model.LocalOnlyReason
import com.livesignalmap.mobile.domain.model.MeasurementSyncStatus
import com.livesignalmap.mobile.domain.model.SpeedTestResult
import com.livesignalmap.mobile.domain.service.SpeedTestService
import com.livesignalmap.mobile.domain.service.CampusLocationChecker
import com.livesignalmap.mobile.domain.service.MeasurementMetadataSource
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.first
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
import java.util.UUID

@OptIn(ExperimentalCoroutinesApi::class)
class MeasurementViewModelTest {

    private val testDispatcher = StandardTestDispatcher()
    private val rememberedMLabConsent = MLabConsentStore(readVersion = { MLabConsentStore.CURRENT_NOTICE_VERSION })

    private lateinit var repository: MeasurementRepository
    private lateinit var dao: FakeMeasurementDao
    private lateinit var networkMonitor: FakeNetworkMonitor
    private lateinit var metadataSource: FakeMetadataSource
    private lateinit var viewModel: MeasurementViewModel
    private var elapsedTimeMillis = 0L
    private var checkCampusLocation: suspend () -> CampusLocationCheck = {
        CampusLocationCheck(CampusLocationStatus.INSIDE, null, Long.MAX_VALUE)
    }
    private val campusLocationChecker = CampusLocationChecker { checkCampusLocation() }

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)

        dao = FakeMeasurementDao()
        repository = MeasurementRepository(dao)

        networkMonitor = FakeNetworkMonitor()
        metadataSource = FakeMetadataSource()

        viewModel = MeasurementViewModel(
            repository = repository,
            speedTestService = FakeSpeedTestService(),
            networkMonitor = networkMonitor,
            metadataSource = metadataSource,
            campusLocationChecker = campusLocationChecker,
            elapsedMillis = { elapsedTimeMillis },
            mLabConsent = rememberedMLabConsent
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
            metadataSource = metadataSource,
            campusLocationChecker = campusLocationChecker,
            elapsedMillis = { elapsedTimeMillis },
            mLabConsent = rememberedMLabConsent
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
        assertTrue(repository.measurements.first().isEmpty())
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
            metadataSource = metadataSource,
            campusLocationChecker = campusLocationChecker,
            elapsedMillis = { elapsedTimeMillis },
            mLabConsent = rememberedMLabConsent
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
            metadataSource = metadataSource,
            campusLocationChecker = campusLocationChecker,
            elapsedMillis = { elapsedTimeMillis },
            mLabConsent = rememberedMLabConsent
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
            metadataSource = metadataSource,
            campusLocationChecker = campusLocationChecker,
            elapsedMillis = { elapsedTimeMillis },
            mLabConsent = rememberedMLabConsent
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
            metadataSource = metadataSource,
            campusLocationChecker = campusLocationChecker,
            elapsedMillis = { elapsedTimeMillis },
            mLabConsent = rememberedMLabConsent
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
            metadataSource = metadataSource,
            campusLocationChecker = campusLocationChecker,
            elapsedMillis = { elapsedTimeMillis },
            mLabConsent = rememberedMLabConsent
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
    fun repeatsCellularMeasurementOnWifiBeforeNetworkCallbackCatchesUp() = runTest {
        verifyRepeatAfterNetworkSwitch(NetworkTransport.CELLULAR, NetworkTransport.WIFI)
    }

    @Test
    fun repeatsWifiMeasurementOnCellularBeforeNetworkCallbackCatchesUp() = runTest {
        verifyRepeatAfterNetworkSwitch(NetworkTransport.WIFI, NetworkTransport.CELLULAR)
    }

    private suspend fun verifyRepeatAfterNetworkSwitch(from: NetworkTransport, to: NetworkTransport) {
        var calls = 0
        recreateViewModel {
            calls++
            SpeedTestResult(85.4, 32.7, 18.0)
        }
        val originalNetwork = networkMonitor.networkState.value.copy(transport = from)
        networkMonitor.updateState(originalNetwork)
        viewModel.startMeasurement(42L)
        testDispatcher.scheduler.runCurrent()
        assertEquals(from, (viewModel.speedTestState.value as SpeedTestState.Success).result.transport)
        val saved = repository.measurements.first().single()

        val newNetwork = originalNetwork.copy(networkId = 102L, transport = to)
        networkMonitor.setSnapshotOverride(newNetwork)
        viewModel.startMeasurement(42L)
        assertEquals(1, calls)
        assertEquals(listOf(saved), repository.measurements.first())

        networkMonitor.updateState(newNetwork)
        testDispatcher.scheduler.runCurrent()

        assertEquals(2, calls)
        assertEquals(to, (viewModel.speedTestState.value as SpeedTestState.Success).result.transport)
        assertEquals(networkMonitor.networkState.value, metadataSource.sessionNetwork)
        val history = repository.measurements.first()
        assertTrue(saved in history)
        val repeated = history.single { it.id != saved.id }
        assertEquals(if (to == NetworkTransport.CELLULAR) "MOBILE" else "WIFI", repeated.networkType)

        viewModel.resetMeasurement()
        testDispatcher.scheduler.runCurrent()
        assertEquals(SpeedTestState.Idle, viewModel.speedTestState.value)
        assertEquals(2, calls)
        assertEquals(history, repository.measurements.first())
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

        advanceTimeBy(1_000)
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

        val savedState = viewModel.speedTestState.value as SpeedTestState.Success
        val result = savedState.result
        assertSame(expected, result.speedTest)
        assertEquals(NetworkTransport.WIFI, result.transport)
        assertEquals(MeasurementMetadata(bssid = "aa:bb:cc:dd:ee:ff", rssi = -65), result.metadata)
        assertEquals(42L, result.auditoriumId)
        assertEquals(startedAt, result.startedAt)
        assertEquals(1, metadataSource.verifications)
        assertEquals(1, metadataSource.closedSessions)

        val saved = repository.measurements.first().single()
        assertEquals(MeasurementSyncStatus.PENDING, savedState.savedStatus)
        assertEquals(savedState.savedStatus, saved.syncStatus)
        assertTrue(saved.capturedByApp)
        assertEquals("WIFI", saved.networkType)
        assertEquals("aa:bb:cc:dd:ee:ff", saved.bssid)
        assertEquals(-65, saved.rssi)
        assertEquals(expected.downloadMbps, saved.downloadSpeed, 0.0)
        assertEquals(expected.uploadMbps, saved.uploadSpeed, 0.0)
        assertEquals(expected.latencyMs, saved.latencyMs)
        assertEquals(42L, saved.auditoriumId)
        assertEquals(startedAt.toEpochMilli(), saved.createdAt)
    }

    @Test
    fun mobileMeasurementUsesOperatorOfActiveDataSubscription() = runTest {
        networkMonitor.updateState(networkMonitor.getCurrentState().copy(transport = NetworkTransport.CELLULAR))
        metadataSource.prepare = { it.recordMobile(7, "MTS") }
        recreateViewModel { SpeedTestResult(50.0, 10.0, null) }

        viewModel.startMeasurement(auditoriumId = 51L)
        runCurrent()

        val savedState = viewModel.speedTestState.value as SpeedTestState.Success
        val result = savedState.result
        assertEquals(NetworkTransport.CELLULAR, result.transport)
        assertEquals(MeasurementMetadata(operator = "MTS"), result.metadata)
        assertEquals(51L, result.auditoriumId)
        assertNull(result.speedTest.latencyMs)
        assertEquals(1, metadataSource.closedSessions)

        val saved = repository.getPendingMeasurements().single()
        assertEquals(MeasurementSyncStatus.PENDING, savedState.savedStatus)
        assertEquals("MOBILE", saved.networkType)
        assertEquals("MTS", saved.operator)
        assertEquals(51L, saved.auditoriumId)
        assertNull(saved.latencyMs)
    }

    @Test
    fun unavailableMetadataStillAllowsMeasurement() = runTest {
        metadataSource.prepare = { it.recordWifi("02:00:00:00:00:00", -127) }
        recreateViewModel { SpeedTestResult(50.0, 10.0, null) }

        viewModel.startMeasurement()
        runCurrent()

        val savedState = viewModel.speedTestState.value as SpeedTestState.Success
        val result = savedState.result
        assertEquals(NetworkTransport.WIFI, result.transport)
        assertEquals(MeasurementMetadata(), result.metadata)
        assertEquals(MeasurementSyncStatus.LOCAL_ONLY, savedState.savedStatus)
        val saved = repository.measurements.first().single()
        assertNull(saved.bssid)
        assertNull(saved.rssi)
        assertEquals(MeasurementSyncStatus.LOCAL_ONLY, saved.syncStatus)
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
        assertTrue(repository.measurements.first().isEmpty())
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
        assertTrue(repository.measurements.first().isEmpty())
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
        assertTrue(repository.measurements.first().isEmpty())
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
        assertTrue(repository.measurements.first().isEmpty())
    }

    @Test
    fun mobileMeasurementWithoutAuditoriumIsLocalOnly() = runTest {
        networkMonitor.updateState(networkMonitor.getCurrentState().copy(transport = NetworkTransport.CELLULAR))
        metadataSource.prepare = { it.recordMobile(7, "MTS") }
        recreateViewModel { SpeedTestResult(50.0, 10.0, null) }

        viewModel.startMeasurement()
        runCurrent()

        assertEquals(MeasurementSyncStatus.LOCAL_ONLY, repository.measurements.first().single().syncStatus)
        assertTrue(repository.getPendingMeasurements().isEmpty())
    }

    @Test
    fun separateMeasurementsHaveDifferentUuidsAndRepeatedObservationDoesNotInsert() = runTest {
        metadataSource.prepare = { it.recordWifi("aa:bb:cc:dd:ee:ff", null) }
        recreateViewModel { SpeedTestResult(50.0, 10.0, null) }

        viewModel.startMeasurement()
        runCurrent()
        val firstResult = viewModel.speedTestState.value
        val firstHistory = viewModel.measurements.first { it.isNotEmpty() }
        assertEquals(firstHistory, viewModel.measurements.first { it.isNotEmpty() })
        assertSame(firstResult, viewModel.speedTestState.value)
        assertEquals(1, repository.getPendingMeasurements().size)

        viewModel.startMeasurement()
        runCurrent()
        val ids = viewModel.measurements.first { it.size == 2 }.map { it.id }
        assertEquals(2, ids.toSet().size)
        assertEquals(ids, ids.map { UUID.fromString(it).toString() })
    }

    @Test
    fun databaseFailureKeepsSpeedResultWithoutClaimingItWasSaved() = runTest {
        val expected = SpeedTestResult(50.125, 10.0, null)
        dao.beforeInsert = { throw IllegalStateException("Нет места для записи") }
        recreateViewModel { expected }

        viewModel.startMeasurement()
        runCurrent()

        val state = viewModel.speedTestState.value as SpeedTestState.Success
        assertSame(expected, state.result.speedTest)
        assertNull(state.savedStatus)
        assertTrue(repository.measurements.first().isEmpty())
    }

    @Test
    fun cancellationAfterCommitKeepsConfirmedResultWithoutAnotherInsert() = runTest {
        val allowResponse = CompletableDeferred<Unit>()
        dao.afterInsert = { allowResponse.await() }
        recreateViewModel { SpeedTestResult(50.0, 10.0, null) }

        viewModel.startMeasurement()
        runCurrent()
        assertEquals(SpeedTestState.Saving, viewModel.speedTestState.value)
        val saved = repository.measurements.first().single()
        viewModel.cancelMeasurement()
        viewModel.startMeasurement()
        allowResponse.complete(Unit)
        runCurrent()

        val state = viewModel.speedTestState.value as SpeedTestState.Success
        assertEquals(saved.syncStatus, state.savedStatus)
        assertEquals(listOf(saved), repository.measurements.first())
    }

    @Test
    fun lostWriteResponseIsResolvedUsingTheSameUuid() = runTest {
        dao.afterInsert = { throw IllegalStateException("Ответ о записи потерян") }
        recreateViewModel { SpeedTestResult(50.0, 10.0, null) }

        viewModel.startMeasurement()
        runCurrent()

        val state = viewModel.speedTestState.value as SpeedTestState.Success
        assertEquals(MeasurementSyncStatus.LOCAL_ONLY, state.savedStatus)
        assertEquals(1, repository.measurements.first().size)
    }

    @Test
    fun outsideWaitsForConsentAndSavesLocallyEvenWithValidBssid() = runTest {
        checkCampusLocation = {
            CampusLocationCheck(CampusLocationStatus.OUTSIDE, LocalOnlyReason.OUTSIDE_CAMPUS, 15_000)
        }
        metadataSource.prepare = { it.recordWifi("aa:bb:cc:dd:ee:ff", -65) }
        var calls = 0
        recreateViewModel {
            calls++
            SpeedTestResult(50.0, 10.0, null)
        }

        viewModel.startMeasurement(auditoriumId = 42L)
        runCurrent()
        assertTrue(viewModel.speedTestState.value is SpeedTestState.ConfirmLocal)
        assertEquals(0, calls)
        assertTrue(repository.measurements.first().isEmpty())

        viewModel.confirmLocalMeasurement()
        runCurrent()

        val saved = repository.measurements.first().single()
        assertEquals(1, calls)
        assertEquals(42L, saved.auditoriumId)
        assertEquals(CampusLocationStatus.OUTSIDE, saved.campusLocationStatus)
        assertEquals(LocalOnlyReason.OUTSIDE_CAMPUS, saved.localOnlyReason)
        assertEquals(MeasurementSyncStatus.LOCAL_ONLY, saved.syncStatus)
        assertTrue(repository.getPendingMeasurements().isEmpty())
    }

    @Test
    fun dismissingUnknownLocationDoesNotStartMeasurement() = runTest {
        checkCampusLocation = { CampusLocationCheck.unknown(LocalOnlyReason.LOCATION_PERMISSION) }
        recreateViewModel { error("Замер не должен начаться") }

        viewModel.startMeasurement()
        runCurrent()
        assertTrue(viewModel.speedTestState.value is SpeedTestState.ConfirmLocal)
        viewModel.cancelMeasurement()
        runCurrent()
        viewModel.confirmLocalMeasurement()

        assertEquals(SpeedTestState.Idle, viewModel.speedTestState.value)
        assertTrue(repository.measurements.first().isEmpty())
    }

    @Test
    fun delayedConsentDiscardsExpiredOutsideClassification() = runTest {
        checkCampusLocation = {
            CampusLocationCheck(CampusLocationStatus.OUTSIDE, LocalOnlyReason.OUTSIDE_CAMPUS, 15_000)
        }
        recreateViewModel { SpeedTestResult(50.0, 10.0, null) }

        viewModel.startMeasurement()
        runCurrent()
        elapsedTimeMillis = 15_001
        viewModel.confirmLocalMeasurement()
        runCurrent()

        val saved = repository.measurements.first().single()
        assertEquals(CampusLocationStatus.UNKNOWN, saved.campusLocationStatus)
        assertEquals(LocalOnlyReason.LOCATION_STALE, saved.localOnlyReason)
    }

    @Test
    fun expiredInsideIsRecheckedOnceAndStillStaleRequiresLocalConsent() = runTest {
        var locationCalls = 0
        var quotaWrites = 0
        checkCampusLocation = {
            locationCalls++
            assertEquals(0, quotaWrites)
            CampusLocationCheck(CampusLocationStatus.INSIDE, null, 15_000)
        }
        metadataSource.prepare = {
            elapsedTimeMillis = 15_001
            it.recordWifi("aa:bb:cc:dd:ee:ff", null)
        }
        var calls = 0
        recreateViewModel(mLabQuota = MLabMeasurementQuota(persist = { quotaWrites++ })) {
            calls++
            SpeedTestResult(50.0, 10.0, null)
        }

        viewModel.startMeasurement()
        runCurrent()
        assertEquals(0, calls)
        assertEquals(2, locationCalls)
        assertEquals(0, quotaWrites)
        val confirmation = viewModel.speedTestState.value as SpeedTestState.ConfirmLocal
        assertEquals(LocalOnlyReason.LOCATION_STALE, confirmation.check.reason)
        viewModel.confirmLocalMeasurement()
        runCurrent()

        assertEquals(1, calls)
        assertEquals(2, locationCalls)
        assertEquals(1, quotaWrites)
        assertEquals(MeasurementSyncStatus.LOCAL_ONLY, repository.measurements.first().single().syncStatus)
        assertTrue(repository.getPendingMeasurements().isEmpty())
    }

    @Test
    fun recheckCanRefreshInsideBeforeQuotaAndQueueResult() = runTest {
        var locationCalls = 0
        var quotaWrites = 0
        checkCampusLocation = {
            assertEquals(0, quotaWrites)
            locationCalls++
            CampusLocationCheck(CampusLocationStatus.INSIDE, null, elapsedTimeMillis + 15_000)
        }
        metadataSource.prepare = {
            elapsedTimeMillis = 15_001
            it.recordWifi("aa:bb:cc:dd:ee:ff", null)
        }
        recreateViewModel(mLabQuota = MLabMeasurementQuota(persist = { quotaWrites++ })) {
            assertEquals(2, locationCalls)
            assertEquals(1, quotaWrites)
            SpeedTestResult(50.0, 10.0, null)
        }

        viewModel.startMeasurement()
        runCurrent()

        assertEquals(CampusLocationStatus.INSIDE, repository.getPendingMeasurements().single().campusLocationStatus)
    }

    @Test
    fun networkCallbackDuringRecheckCancelsItWithoutReservingQuota() = runTest {
        var locationCalls = 0
        var quotaWrites = 0
        var cancelled = false
        checkCampusLocation = {
            if (++locationCalls == 1) {
                CampusLocationCheck(CampusLocationStatus.INSIDE, null, 15_000)
            } else {
                try {
                    awaitCancellation()
                } finally {
                    cancelled = true
                }
            }
        }
        metadataSource.prepare = { elapsedTimeMillis = 15_001 }
        recreateViewModel(mLabQuota = MLabMeasurementQuota(persist = { quotaWrites++ })) {
            error("The measurement must not start")
        }
        viewModel.startMeasurement()
        runCurrent()
        assertEquals(2, locationCalls)
        assertEquals(SpeedTestState.CheckingLocation, viewModel.speedTestState.value)

        networkMonitor.updateState(networkMonitor.networkState.value.copy(networkId = 102))
        runCurrent()

        assertTrue(cancelled)
        assertNetworkChangedError()
        assertEquals(0, quotaWrites)
        assertTrue(repository.measurements.first().isEmpty())
    }

    @Test
    fun quotaChecksLiveNetworkAfterRecheckEvenIfCallbackIsDelayed() = runTest {
        var locationCalls = 0
        var quotaWrites = 0
        var measurements = 0
        val original = networkMonitor.networkState.value
        checkCampusLocation = {
            locationCalls++
            CampusLocationCheck(CampusLocationStatus.INSIDE, null, elapsedTimeMillis + 15_000)
        }
        metadataSource.prepare = { elapsedTimeMillis = 15_001 }
        val quota = MLabMeasurementQuota(
            read = {
                assertEquals(2, locationCalls)
                // The synchronous snapshot has changed, but the observer still has the old network.
                networkMonitor.setSnapshotOverride(original.copy(networkId = 102))
                null
            },
            persist = { quotaWrites++ },
            io = StandardTestDispatcher(testScheduler)
        )
        recreateViewModel(mLabQuota = quota) {
            measurements++
            SpeedTestResult(50.0, 10.0, null)
        }
        viewModel.startMeasurement()
        runCurrent()

        assertEquals(original, networkMonitor.networkState.value)
        assertNetworkChangedError()
        assertEquals(0, measurements)
        assertEquals(0, quotaWrites)
        assertTrue(repository.measurements.first().isEmpty())
    }

    @Test
    fun refreshedInsideInDemoStillSavesOnlyLocally() = runTest {
        var locationCalls = 0
        checkCampusLocation = {
            locationCalls++
            CampusLocationCheck(CampusLocationStatus.INSIDE, null, elapsedTimeMillis + 15_000)
        }
        metadataSource.prepare = {
            elapsedTimeMillis = 15_001
            it.recordWifi("aa:bb:cc:dd:ee:ff", null)
        }
        val mode = AppModeStore()
        mode.select(AppMode.DEMO)
        recreateViewModel(appMode = mode) { SpeedTestResult(50.0, 10.0, null) }
        viewModel.startMeasurement()
        runCurrent()

        assertEquals(2, locationCalls)
        val saved = repository.measurements.first().single()
        assertEquals(CampusLocationStatus.INSIDE, saved.campusLocationStatus)
        assertEquals(MeasurementSyncStatus.LOCAL_ONLY, saved.syncStatus)
        assertEquals(LocalOnlyReason.DEMO_MODE, saved.localOnlyReason)
        assertTrue(repository.getPendingMeasurements().isEmpty())
    }

    @Test
    fun cancellingLocationCheckReleasesRequestWithoutStartingMeasurement() = runTest {
        var released = false
        checkCampusLocation = {
            try {
                CompletableDeferred<CampusLocationCheck>().await()
            } finally {
                released = true
            }
        }
        recreateViewModel { error("Замер не должен начаться") }

        viewModel.startMeasurement()
        runCurrent()
        assertEquals(SpeedTestState.CheckingLocation, viewModel.speedTestState.value)
        viewModel.cancelMeasurement()
        runCurrent()

        assertTrue(released)
        assertEquals(SpeedTestState.Idle, viewModel.speedTestState.value)
        assertTrue(repository.measurements.first().isEmpty())
    }

    @Test
    fun oldPendingMeasurementWithoutCampusCheckStaysInHistoryOnly() = runTest {
        metadataSource.prepare = { it.recordWifi("aa:bb:cc:dd:ee:ff", null) }
        recreateViewModel { SpeedTestResult(50.0, 10.0, null) }
        viewModel.startMeasurement()
        runCurrent()

        val verified = repository.getPendingMeasurements().single()
        val old = verified.copy(id = "prior-v2", campusLocationStatus = null)
        dao.insert(old)

        assertTrue(repository.measurements.first().contains(old))
        assertEquals(listOf(verified), repository.getPendingMeasurements())
    }

    @Test
    fun demoMeasurementSavesRealResultWithoutSchedulingOrEnteringPendingQueue() = runTest {
        val mode = AppModeStore(read = { "DEMO" })
        var enqueued = 0
        repository = MeasurementRepository(dao) { enqueued++ }
        metadataSource.prepare = { it.recordWifi("aa:bb:cc:dd:ee:ff", -65) }
        val result = SpeedTestResult(84.5, 23.75, 18.0)
        recreateViewModel(appMode = mode) { result }

        assertTrue(repository.measurements.first().isEmpty())
        viewModel.startMeasurement()
        runCurrent()

        val saved = repository.measurements.first().single()
        val success = viewModel.speedTestState.value as SpeedTestState.Success
        assertSame(result, success.result.speedTest)
        assertEquals(result.downloadMbps, saved.downloadSpeed, 0.0)
        assertEquals(result.uploadMbps, saved.uploadSpeed, 0.0)
        assertEquals(result.latencyMs, saved.latencyMs)
        assertEquals(MeasurementSyncStatus.LOCAL_ONLY, success.savedStatus)
        assertEquals(MeasurementSyncStatus.LOCAL_ONLY, saved.syncStatus)
        assertEquals(LocalOnlyReason.DEMO_MODE, saved.localOnlyReason)
        assertTrue(saved.capturedByApp)
        assertTrue(repository.getPendingMeasurements().isEmpty())
        assertEquals(0, enqueued)
    }

    @Test
    fun changingModeDuringMeasurementUsesStartingModeAndPreservesMainQueue() = runTest {
        val mode = AppModeStore()
        var enqueued = 0
        repository = MeasurementRepository(dao) { enqueued++ }
        metadataSource.prepare = { it.recordWifi("aa:bb:cc:dd:ee:ff", -65) }
        var result = CompletableDeferred<SpeedTestResult>()
        recreateViewModel(appMode = mode) { result.await() }

        viewModel.startMeasurement()
        runCurrent()
        assertEquals(SpeedTestState.Running, viewModel.speedTestState.value)
        mode.select(AppMode.DEMO)
        result.complete(SpeedTestResult(86.0, 25.0, 16.0))
        runCurrent()
        val pending = repository.getPendingMeasurements().single()

        result = CompletableDeferred()
        viewModel.startMeasurement()
        runCurrent()
        assertEquals(SpeedTestState.Running, viewModel.speedTestState.value)
        mode.select(AppMode.MAIN)
        result.complete(SpeedTestResult(77.0, 21.0, 22.0))
        runCurrent()

        assertEquals(listOf(pending), repository.getPendingMeasurements())
        assertEquals(1, enqueued)
        val demo = repository.measurements.first().single { it.id != pending.id }
        assertEquals(MeasurementSyncStatus.LOCAL_ONLY, demo.syncStatus)
        assertEquals(LocalOnlyReason.DEMO_MODE, demo.localOnlyReason)
    }

    @Test
    fun withoutConsentServiceAndHistoryStayUntouchedEvenAfterDeclining() = runTest {
        var calls = 0
        recreateViewModel(mLabConsent = MLabConsentStore()) { calls++; consentTestResult }
        assertEquals(SpeedTestState.Idle, viewModel.speedTestState.value)
        viewModel.startMeasurement()
        val prompt = consentPrompt()
        runCurrent()
        assertEquals(0, calls)

        viewModel.respondToMLabConsent(prompt, null)
        viewModel.respondToMLabConsent(prompt, true)
        runCurrent()
        assertEquals(SpeedTestState.Idle, viewModel.speedTestState.value)
        assertFalse(viewModel.mLabConsentRemembered.value)
        assertEquals(0, calls)
        assertTrue(repository.measurements.first().isEmpty())
    }

    @Test
    fun oneTimeConsentAllowsOneMeasurementAndAStalePromptCannotAuthorizeTheNext() = runTest {
        var calls = 0
        recreateViewModel(mLabConsent = MLabConsentStore()) { calls++; consentTestResult }
        viewModel.startMeasurement()
        val firstPrompt = consentPrompt()
        viewModel.respondToMLabConsent(firstPrompt, false)
        runCurrent()
        assertEquals(1, calls)
        assertFalse(viewModel.mLabConsentRemembered.value)

        viewModel.startMeasurement()
        val nextPrompt = consentPrompt()
        assertNotSame(firstPrompt, nextPrompt)
        viewModel.respondToMLabConsent(firstPrompt, true)
        runCurrent()
        assertSame(nextPrompt, viewModel.speedTestState.value)
        assertEquals(1, calls)
        assertEquals(1, repository.measurements.first().size)
    }

    @Test
    fun rememberedConsentDoesNotAutoStartAndRevocationRequiresConsentAgain() = runTest {
        var savedVersion: Int? = null
        fun newStore() = MLabConsentStore({ savedVersion }, { savedVersion = it })
        var calls = 0
        recreateViewModel(mLabConsent = newStore()) { calls++; consentTestResult }
        viewModel.startMeasurement()
        viewModel.respondToMLabConsent(consentPrompt(), true)
        runCurrent()
        assertEquals(1, calls)
        assertEquals(MLabConsentStore.CURRENT_NOTICE_VERSION, savedVersion)

        recreateViewModel(mLabConsent = newStore()) { calls++; consentTestResult }
        runCurrent()
        assertEquals(SpeedTestState.Idle, viewModel.speedTestState.value)
        assertEquals(1, calls)
        viewModel.startMeasurement()
        runCurrent()
        assertEquals(2, calls)

        viewModel.revokeMLabConsent()
        assertNull(savedVersion)
        viewModel.startMeasurement()
        consentPrompt()
        runCurrent()
        assertEquals(2, calls)
    }

    @Test
    fun demoRequiresConsentAndKeepsItsLocalOnlyPolicyAfterSwitchingToMain() = runTest {
        val mode = AppModeStore(read = { "DEMO" })
        var calls = 0
        recreateViewModel(appMode = mode, mLabConsent = MLabConsentStore()) { calls++; consentTestResult }
        viewModel.startMeasurement()
        val prompt = consentPrompt()
        mode.select(AppMode.MAIN)
        runCurrent()
        assertEquals(0, calls)

        viewModel.respondToMLabConsent(prompt, false)
        runCurrent()
        assertEquals(1, calls)
        val saved = repository.measurements.first().single()
        assertEquals(MeasurementSyncStatus.LOCAL_ONLY, saved.syncStatus)
        assertEquals(LocalOnlyReason.DEMO_MODE, saved.localOnlyReason)
        assertTrue(repository.getPendingMeasurements().isEmpty())
    }

    @Test
    fun outsideCampusRequiresConsentBeforeConfirmingLocalSave() = runTest {
        var calls = 0
        checkCampusLocation = {
            CampusLocationCheck(CampusLocationStatus.OUTSIDE, LocalOnlyReason.OUTSIDE_CAMPUS)
        }
        recreateViewModel(mLabConsent = MLabConsentStore()) { calls++; consentTestResult }
        viewModel.startMeasurement()
        val prompt = consentPrompt()
        viewModel.confirmLocalMeasurement()
        runCurrent()
        assertSame(prompt, viewModel.speedTestState.value)
        assertEquals(0, calls)

        viewModel.respondToMLabConsent(prompt, false)
        runCurrent()
        assertTrue(viewModel.speedTestState.value is SpeedTestState.ConfirmLocal)
        assertEquals(0, calls)
        viewModel.confirmLocalMeasurement()
        runCurrent()
        assertEquals(1, calls)
        assertEquals(MeasurementSyncStatus.LOCAL_ONLY, repository.measurements.first().single().syncStatus)
        assertTrue(repository.getPendingMeasurements().isEmpty())
    }

    @Test
    fun retryAfterErrorRequiresNewOneTimeConsent() = runTest {
        var calls = 0
        recreateViewModel(mLabConsent = MLabConsentStore()) {
            calls++
            throw IllegalStateException("test failure")
        }
        viewModel.startMeasurement()
        viewModel.respondToMLabConsent(consentPrompt(), false)
        runCurrent()
        assertTrue(viewModel.speedTestState.value is SpeedTestState.Error)
        viewModel.startMeasurement()
        consentPrompt()
        runCurrent()
        assertEquals(1, calls)
        assertTrue(repository.measurements.first().isEmpty())
    }

    @Test
    fun concurrentStartsAndRepeatedConfirmationRunOnlyOneMeasurement() = runTest {
        val result = CompletableDeferred<SpeedTestResult>()
        var calls = 0
        recreateViewModel(mLabConsent = MLabConsentStore()) { calls++; result.await() }

        withContext(Dispatchers.Default) {
            coroutineScope { repeat(12) { launch { viewModel.startMeasurement() } } }
        }
        val prompt = consentPrompt()
        assertEquals(0, calls)
        repeat(5) { viewModel.respondToMLabConsent(prompt, false) }
        runCurrent()
        assertEquals(SpeedTestState.Running, viewModel.speedTestState.value)
        viewModel.startMeasurement()
        result.complete(consentTestResult)
        runCurrent()
        assertEquals(1, calls)
        assertEquals(1, repository.measurements.first().size)
    }

    @Test
    fun quotaIsSharedAcrossModesAndWallClockChangesDoNotReleaseIt() = runTest {
        val mode = AppModeStore()
        val quota = quotaWithOneSlotLeft()
        var wallTime = Instant.parse("2026-12-11T12:00:00Z")
        var calls = 0
        recreateViewModel(now = { wallTime }, appMode = mode, mLabQuota = quota) {
            calls++
            consentTestResult
        }
        viewModel.startMeasurement()
        runCurrent()
        assertEquals(1, calls)

        mode.select(AppMode.DEMO)
        wallTime = wallTime.plus(Duration.ofDays(30))
        viewModel.startMeasurement()
        runCurrent()
        assertEquals(SpeedTestState.QuotaReached(Duration.ofHours(24)), viewModel.speedTestState.value)
        wallTime = wallTime.minus(Duration.ofDays(60))
        viewModel.startMeasurement()
        runCurrent()
        assertEquals(SpeedTestState.QuotaReached(Duration.ofHours(24)), viewModel.speedTestState.value)
        assertEquals(1, calls)
        assertEquals(1, repository.measurements.first().size)

        elapsedTimeMillis += Duration.ofHours(24).toMillis()
        runCurrent()
        assertEquals(1, calls)
        viewModel.startMeasurement()
        runCurrent()
        assertEquals(2, calls)
    }

    @Test
    fun consentDeclineVpnAndCancellationBeforeServiceLeaveTheLastSlotAvailable() = runTest {
        val quota = quotaWithOneSlotLeft()
        val consent = MLabConsentStore()
        var calls = 0
        recreateViewModel(mLabConsent = consent, mLabQuota = quota) { calls++; consentTestResult }
        viewModel.startMeasurement()
        viewModel.respondToMLabConsent(consentPrompt(), null)
        runCurrent()

        val normal = networkMonitor.getCurrentState()
        networkMonitor.updateState(normal.copy(isVpnActive = true))
        viewModel.startMeasurement()
        runCurrent()
        assertTrue(viewModel.speedTestState.value is SpeedTestState.Error)
        networkMonitor.updateState(normal)

        val location = CompletableDeferred<CampusLocationCheck>()
        checkCampusLocation = { location.await() }
        viewModel.startMeasurement()
        viewModel.respondToMLabConsent(consentPrompt(), true)
        runCurrent()
        assertEquals(SpeedTestState.CheckingLocation, viewModel.speedTestState.value)
        viewModel.cancelMeasurement()
        runCurrent()
        assertEquals(0, calls)

        location.complete(CampusLocationCheck(CampusLocationStatus.INSIDE, null, Long.MAX_VALUE))
        viewModel.startMeasurement()
        runCurrent()
        assertEquals(1, calls)
        assertTrue(viewModel.speedTestState.value is SpeedTestState.Success)
    }

    @Test
    fun cancellationAfterEnteringServiceSpendsQuota() = runTest {
        val quota = quotaWithOneSlotLeft()
        var calls = 0
        val result = CompletableDeferred<SpeedTestResult>()
        recreateViewModel(mLabQuota = quota) { calls++; result.await() }
        viewModel.startMeasurement()
        runCurrent()
        assertEquals(1, calls)
        viewModel.cancelMeasurement()
        runCurrent()

        viewModel.startMeasurement()
        runCurrent()
        assertEquals(SpeedTestState.QuotaReached(Duration.ofHours(24)), viewModel.speedTestState.value)
        assertEquals(1, calls)
        assertTrue(repository.measurements.first().isEmpty())
    }

    @Test
    fun serviceFailureSpendsQuota() = runTest {
        val quota = quotaWithOneSlotLeft()
        var calls = 0
        recreateViewModel(mLabQuota = quota) { calls++; error("test failure") }
        viewModel.startMeasurement()
        runCurrent()
        assertTrue(viewModel.speedTestState.value is SpeedTestState.Error)

        viewModel.startMeasurement()
        runCurrent()
        assertEquals(SpeedTestState.QuotaReached(Duration.ofHours(24)), viewModel.speedTestState.value)
        assertEquals(1, calls)
    }

    private suspend fun quotaWithOneSlotLeft(): MLabMeasurementQuota =
        MLabMeasurementQuota(elapsedMillis = { elapsedTimeMillis }).also { quota ->
            repeat(39) { quota.reserve() }
        }

    private fun consentPrompt(): SpeedTestState.ConfirmMLabConsent =
        viewModel.speedTestState.value as SpeedTestState.ConfirmMLabConsent

    private val consentTestResult = SpeedTestResult(67.0, 23.0, 17.0)

    private class FakeMetadataSource : MeasurementMetadataSource {
        var prepare: suspend (MeasurementMetadataObservation) -> Unit = {}
        var beforeVerification: suspend () -> Unit = {}
        lateinit var observation: MeasurementMetadataObservation
        var closedSessions = 0
        var verifications = 0
        lateinit var sessionNetwork: NetworkState

        override suspend fun <T> withSession(
            network: NetworkState,
            operation: suspend (MeasurementMetadataSource.Session) -> T
        ): T {
            sessionNetwork = network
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
        appMode: AppModeStore = AppModeStore(),
        mLabConsent: MLabConsentStore = rememberedMLabConsent,
        mLabQuota: MLabMeasurementQuota = MLabMeasurementQuota(),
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
            campusLocationChecker = campusLocationChecker,
            elapsedMillis = { elapsedTimeMillis },
            now = now,
            appMode = appMode,
            mLabConsent = mLabConsent,
            mLabQuota = mLabQuota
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
            metadataSource = metadataSource,
            campusLocationChecker = campusLocationChecker,
            elapsedMillis = { elapsedTimeMillis },
            mLabConsent = rememberedMLabConsent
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
