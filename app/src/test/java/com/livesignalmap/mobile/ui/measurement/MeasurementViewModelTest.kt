package com.livesignalmap.mobile.ui.measurement

import androidx.lifecycle.viewModelScope
import com.livesignalmap.mobile.data.local.dao.FakeMeasurementDao
import com.livesignalmap.mobile.data.network.FakeNetworkMonitor
import com.livesignalmap.mobile.data.repository.MeasurementRepository
import com.livesignalmap.mobile.data.speedtest.FakeSpeedTestService
import com.livesignalmap.mobile.domain.exception.MeasurementRateLimitedException
import com.livesignalmap.mobile.domain.model.SpeedTestResult
import com.livesignalmap.mobile.domain.service.SpeedTestService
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

@OptIn(ExperimentalCoroutinesApi::class)
class MeasurementViewModelTest {

    private val testDispatcher = StandardTestDispatcher()

    private lateinit var repository: MeasurementRepository
    private lateinit var networkMonitor: FakeNetworkMonitor
    private lateinit var viewModel: MeasurementViewModel

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)

        repository = MeasurementRepository(
            FakeMeasurementDao()
        )

        networkMonitor = FakeNetworkMonitor()

        viewModel = MeasurementViewModel(
            repository = repository,
            speedTestService = FakeSpeedTestService(),
            networkMonitor = networkMonitor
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

        val result = (state as SpeedTestState.Success).result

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
            networkMonitor = networkMonitor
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
            networkMonitor = networkMonitor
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
        assertEquals(SpeedTestState.Success(expected), viewModel.speedTestState.value)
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
            networkMonitor = networkMonitor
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
            networkMonitor = networkMonitor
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
            networkMonitor = networkMonitor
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
            networkMonitor = networkMonitor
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
            networkMonitor = networkMonitor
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
