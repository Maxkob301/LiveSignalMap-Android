package com.livesignalmap.mobile.ui.screens

import androidx.lifecycle.viewModelScope
import com.livesignalmap.mobile.data.AppMode
import com.livesignalmap.mobile.data.AppModeStore
import com.livesignalmap.mobile.data.model.AuditoriumMapRegionDto
import com.livesignalmap.mobile.data.model.MobileHeatmapDto
import com.livesignalmap.mobile.data.model.WifiHeatmapDto
import com.livesignalmap.mobile.data.network.ApiService
import com.livesignalmap.mobile.data.repository.HeatmapRepository
import com.livesignalmap.mobile.data.repository.DemoHeatmapSource
import com.livesignalmap.mobile.domain.model.MeasurementPeriod
import com.livesignalmap.mobile.domain.model.WifiHeatmapAggregate
import com.livesignalmap.mobile.domain.model.MobileHeatmapAggregate
import com.livesignalmap.mobile.data.repository.toAggregate
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancel
import kotlinx.coroutines.withContext
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

@OptIn(ExperimentalCoroutinesApi::class)
class HeatmapViewModelTest {
    private val regions = listOf(
        AuditoriumMapRegionDto(42L, "STR20-F1-185", "room_001"),
        AuditoriumMapRegionDto(77L, "STR20-F1-127", "room_010")
    )
    private val now = Instant.parse("2027-01-03T08:15:12.123Z")
    private val wifi = WifiHeatmapDto(42, "185", "STR20", 92.1234, 17.1245, null, null, 3, 2)
    private val mobile = MobileHeatmapDto(42, "185", "STR20", "Operator", 45.1234, 12.1245, null, 3, 2)

    @Test
    fun usesTheSameUtcBoundsForBothLayersAndEachPeriod() = runTest {
        val api = TestApi()
        withViewModel(api) { model ->
            runCurrent()
            val bounds = listOf(
                MeasurementPeriod.LAST_30_DAYS to "2026-12-04T08:15:12.123",
                MeasurementPeriod.LAST_24_HOURS to "2027-01-02T08:15:12.123",
                MeasurementPeriod.LAST_7_DAYS to "2026-12-27T08:15:12.123",
                MeasurementPeriod.ALL_TIME to "0001-01-01T00:00:00"
            )
            for ((period, from) in bounds) {
                model.selectPeriod(period)
                runCurrent()
                assertEquals(period, model.uiState.value.period)
                assertEquals(from to "2027-01-03T08:15:12.123", api.wifiQueries.last())
                assertEquals(api.wifiQueries.last(), api.mobileQueries.last())
            }
            assertEquals(4, api.wifiQueries.size)
            assertEquals(4, api.mobileQueries.size)
            assertEquals(1, api.directoryCalls)
        }
    }

    @Test
    fun publishesEachLayerSeparatelyAndDistinguishesErrorsFromEmptySuccess() = runTest {
        val blocked = CompletableDeferred<List<MobileHeatmapDto>>()
        val api = TestApi().apply {
            loadWifi = { throw IOException() }
            loadMobile = { blocked.await() }
        }
        withViewModel(api) { model ->
            runCurrent()
            assertEquals(HeatmapLayerState.Failed<WifiHeatmapAggregate>(), model.uiState.value.wifi)
            assertEquals(HeatmapLayerState.Loading<MobileHeatmapAggregate>(), model.uiState.value.mobile)
            blocked.complete(emptyList())
            runCurrent()
            assertEquals(HeatmapLayerState.Loaded(emptyList<MobileHeatmapAggregate>()), model.uiState.value.mobile)
            api.loadWifi = { listOf(wifi) }
            api.loadMobile = { throw IOException() }
            model.loadHeatmap()
            runCurrent()
            assertEquals(HeatmapLayerState.Loaded(listOf(wifi.toAggregate())), model.uiState.value.wifi)
            assertEquals(HeatmapLayerState.Failed(emptyList<MobileHeatmapAggregate>()), model.uiState.value.mobile)
        }
    }

    @Test
    fun keepsOnlyCurrentPeriodCacheAndCoalescesRefreshUntilFinished() = runTest {
        val api = TestApi().apply {
            loadWifi = { listOf(wifi) }
            loadMobile = { listOf(mobile) }
        }
        withViewModel(api) { model ->
            runCurrent()
            val refresh = CompletableDeferred<List<WifiHeatmapDto>>()
            api.loadWifi = { refresh.await() }
            api.loadMobile = { throw IOException() }
            model.loadHeatmap()
            repeat(3) { model.loadHeatmap() }
            runCurrent()
            assertEquals(2, api.wifiQueries.size)
            assertEquals(HeatmapLayerState.Loading(listOf(wifi.toAggregate())), model.uiState.value.wifi)
            assertEquals(HeatmapLayerState.Failed(listOf(mobile.toAggregate())), model.uiState.value.mobile)
            refresh.completeExceptionally(IOException())
            runCurrent()
            assertEquals(HeatmapLayerState.Failed(listOf(wifi.toAggregate())), model.uiState.value.wifi)
            model.selectPeriod(MeasurementPeriod.LAST_7_DAYS)
            assertNull(model.uiState.value.wifi.data)
            assertNull(model.uiState.value.mobile.data)
            runCurrent()
            assertEquals(HeatmapLayerState.Failed<WifiHeatmapAggregate>(), model.uiState.value.wifi)
            model.selectPeriod(MeasurementPeriod.LAST_30_DAYS)
            assertEquals(listOf(wifi.toAggregate()), model.uiState.value.wifi.data)
            api.loadWifi = { emptyList() }
            runCurrent()
            assertEquals(HeatmapLayerState.Loaded(emptyList<WifiHeatmapAggregate>()), model.uiState.value.wifi)
        }
    }

    @Test
    fun lateResponseFromCancelledPeriodCannotOverwriteNewPeriod() = runTest {
        val old = CompletableDeferred<List<WifiHeatmapDto>>()
        val api = TestApi().apply { loadWifi = { withContext(NonCancellable) { old.await() } } }
        withViewModel(api) { model ->
            try {
                runCurrent()
                api.loadWifi = { listOf(wifi) }
                model.selectPeriod(MeasurementPeriod.ALL_TIME)
                runCurrent()
                old.complete(emptyList())
                runCurrent()
                assertEquals(MeasurementPeriod.ALL_TIME, model.uiState.value.period)
                assertEquals(HeatmapLayerState.Loaded(listOf(wifi.toAggregate())), model.uiState.value.wifi)
            } finally {
                old.complete(emptyList())
            }
        }
    }

    @Test
    fun publishesAuditoriumMappingsWhileBothHeatmapsAreStillLoading() = runTest {
        val statistics = CompletableDeferred<Unit>()
        val api = TestApi { statistics.await() }
        api.loadRegions = { regions }
        withViewModel(api) { viewModel ->
            assertEquals(AuditoriumDirectoryState.Loading(), viewModel.uiState.value.directory)
            runCurrent()
            assertEquals(AuditoriumDirectoryState.Loaded(regions), viewModel.uiState.value.directory)
            assertTrue(viewModel.uiState.value.isLoading)

            statistics.complete(Unit)
            runCurrent()
            assertFalse(viewModel.uiState.value.isLoading)
            assertEquals(AuditoriumDirectoryState.Loaded(regions), viewModel.uiState.value.directory)
        }
    }

    @Test
    fun initialFailureIsNotAnEmptySuccess() = runTest {
        val api = TestApi().apply { loadRegions = { throw IOException() } }
        withViewModel(api) { viewModel ->
            runCurrent()

            val directory = viewModel.uiState.value.directory
            assertEquals(AuditoriumDirectoryState.Failed(emptyList()), directory)
            assertEquals(AuditoriumDirectoryNotice.FAILED, directory.noticeFor("room_020"))
        }
    }

    @Test
    fun retryAfterInitialFailureCanLoadMappings() = runTest {
        val api = TestApi().apply { loadRegions = { throw IOException() } }
        withViewModel(api) { viewModel ->
            runCurrent()
            val response = CompletableDeferred<List<AuditoriumMapRegionDto>>()
            api.loadRegions = { response.await() }
            viewModel.loadAuditoriumDirectory()
            runCurrent()
            assertEquals(AuditoriumDirectoryNotice.LOADING, viewModel.uiState.value.directory.noticeFor("room_001"))

            response.complete(regions)
            runCurrent()
            assertEquals(AuditoriumDirectoryState.Loaded(regions), viewModel.uiState.value.directory)
            assertEquals(2, api.directoryCalls)
        }
    }

    @Test
    fun refreshFailurePreservesLastMappings() = runTest {
        val api = TestApi().apply { loadRegions = { regions } }
        withViewModel(api) { viewModel ->
            runCurrent()
            api.loadRegions = { throw IOException() }
            viewModel.loadAuditoriumDirectory()
            runCurrent()

            val directory = viewModel.uiState.value.directory
            assertEquals(AuditoriumDirectoryState.Failed(regions), directory)
            assertNull(directory.noticeFor("room_001"))
            assertEquals(AuditoriumDirectoryNotice.FAILED, directory.noticeFor("unknown"))
        }
    }

    @Test
    fun successfulEmptyResponseClearsOldMappings() = runTest {
        val api = TestApi().apply { loadRegions = { regions } }
        withViewModel(api) { viewModel ->
            runCurrent()
            api.loadRegions = { emptyList() }
            viewModel.loadAuditoriumDirectory()
            runCurrent()

            val directory = viewModel.uiState.value.directory
            assertEquals(AuditoriumDirectoryState.Loaded(emptyList()), directory)
            assertEquals(AuditoriumDirectoryNotice.MISSING, directory.noticeFor("room_001"))
        }
    }

    @Test
    fun reportsMissingRegionOnlyAfterSuccessfulResponse() = runTest {
        val api = TestApi().apply { loadRegions = { regions } }
        withViewModel(api) { viewModel ->
            val missing = "room_020"
            assertEquals(AuditoriumDirectoryNotice.LOADING, viewModel.uiState.value.directory.noticeFor(missing))
            runCurrent()

            val directory = viewModel.uiState.value.directory
            assertEquals(AuditoriumDirectoryNotice.MISSING, directory.noticeFor(missing))
            assertNull(directory.noticeFor("room_001"))
            assertNull(directory.noticeFor(null))
        }
    }

    @Test
    fun cancelledRefreshRestoresLastStateWithoutPublishingFailure() = runTest {
        val api = TestApi().apply { loadRegions = { regions } }
        withViewModel(api) { viewModel ->
            runCurrent()
            val response = CompletableDeferred<List<AuditoriumMapRegionDto>>()
            api.loadRegions = { response.await() }
            viewModel.loadAuditoriumDirectory()
            runCurrent()
            assertEquals(AuditoriumDirectoryState.Loading(regions), viewModel.uiState.value.directory)

            response.cancel()
            runCurrent()
            assertEquals(AuditoriumDirectoryState.Loaded(regions), viewModel.uiState.value.directory)
        }
    }

    @Test
    fun repeatedRetriesDoNotDuplicateAnActiveRequest() = runTest {
        val response = CompletableDeferred<List<AuditoriumMapRegionDto>>()
        val api = TestApi().apply { loadRegions = { response.await() } }
        withViewModel(api) { viewModel ->
            runCurrent()
            viewModel.loadAuditoriumDirectory()
            viewModel.loadHeatmap()
            viewModel.loadAuditoriumDirectory()
            runCurrent()
            assertEquals(1, api.directoryCalls)

            response.complete(regions)
            runCurrent()
            assertEquals(AuditoriumDirectoryState.Loaded(regions), viewModel.uiState.value.directory)
        }
    }

    @Test
    fun startsAndRefreshesInDemoWithoutCallingBackend() = runTest {
        val api = TestApi()
        val mode = AppModeStore(read = { "DEMO" })
        withViewModel(api, mode) { model ->
            runCurrent()
            assertEquals(AppMode.DEMO, model.uiState.value.appMode)
            assertTrue(model.uiState.value.wifi.data.orEmpty().isNotEmpty())
            assertTrue(model.uiState.value.mobile.data.orEmpty().isNotEmpty())
            assertTrue(model.uiState.value.directory.mappings.isNotEmpty())
            model.selectPeriod(MeasurementPeriod.ALL_TIME)
            runCurrent()
            model.loadHeatmap()
            runCurrent()
            assertEquals(0, api.wifiQueries.size)
            assertEquals(0, api.mobileQueries.size)
            assertEquals(0, api.directoryCalls)
        }
    }

    @Test
    fun switchingWithActiveRequestsIsolatesLayersAndDirectoryAndRestoresRealCache() = runTest {
        val api = TestApi().apply {
            loadWifi = { listOf(wifi) }
            loadMobile = { listOf(mobile) }
            loadRegions = { regions }
        }
        val mode = AppModeStore()
        val late = CompletableDeferred<Unit>()
        withViewModel(api, mode) { model ->
            try {
                runCurrent()
                model.selectOperator("Operator")
                api.loadWifi = { withContext(NonCancellable) { late.await(); emptyList() } }
                api.loadMobile = { withContext(NonCancellable) { late.await(); emptyList() } }
                api.loadRegions = { withContext(NonCancellable) { late.await(); emptyList() } }
                model.loadHeatmap()
                model.loadAuditoriumDirectory()
                runCurrent()
                mode.select(AppMode.DEMO)
                runCurrent()
                val demo = model.uiState.value
                assertEquals(AppMode.DEMO, demo.appMode)
                assertNull(demo.selectedOperator)
                model.selectOperator(demo.availableOperators.first())
                assertTrue(demo.wifi.data.orEmpty().single().auditoriumId < 0)
                assertTrue(demo.mobile.data.orEmpty().all { it.auditoriumId < 0 })
                assertTrue(demo.directory.mappings.all { it.auditoriumId < 0 })
                assertEquals(regions, model.realAuditoriumMappings)
                model.selectPeriod(MeasurementPeriod.ALL_TIME)
                runCurrent()
                assertEquals(MeasurementPeriod.ALL_TIME, model.uiState.value.period)

                api.loadWifi = { throw IOException() }
                api.loadMobile = { throw IOException() }
                api.loadRegions = { throw IOException() }
                mode.select(AppMode.MAIN)
                runCurrent()
                late.complete(Unit)
                runCurrent()
                val main = model.uiState.value
                assertEquals(AppMode.MAIN, main.appMode)
                assertEquals("Operator", main.selectedOperator)
                assertEquals(MeasurementPeriod.LAST_30_DAYS, main.period)
                assertEquals(HeatmapLayerState.Failed(listOf(wifi.toAggregate())), main.wifi)
                assertEquals(HeatmapLayerState.Failed(listOf(mobile.toAggregate())), main.mobile)
                assertEquals(AuditoriumDirectoryState.Failed(regions), main.directory)
            } finally {
                late.complete(Unit)
            }
        }
    }

    @Test
    fun selectsOnlyKnownOperatorsLocallyAndReturnsToOverall() = runTest {
        val overall = mobile.copy(operator = null, medianDownloadSpeed = 100.0)
        val api = TestApi().apply {
            loadWifi = { listOf(wifi) }
            loadMobile = { listOf(mobile, overall, mobile.copy(operator = "Alpha"), mobile.copy(auditoriumId = 77)) }
        }
        withViewModel(api) { model ->
            runCurrent()
            assertNull(model.uiState.value.selectedOperator)
            assertEquals(listOf("Alpha", "Operator"), model.uiState.value.availableOperators)
            model.selectOperator("Operator")
            assertEquals("Operator", model.uiState.value.selectedOperator)
            model.selectOperator("operator")
            assertEquals("Operator", model.uiState.value.selectedOperator)
            model.selectOperator(null)
            assertNull(model.uiState.value.selectedOperator)
            assertEquals(listOf(wifi.toAggregate()), model.uiState.value.wifi.data)
            runCurrent()
            assertEquals(1, api.wifiQueries.size)
            assertEquals(1, api.mobileQueries.size)
        }
    }

    @Test
    fun keepsSelectionUntilCurrentPeriodSuccessfullyLoadsWithoutThatOperator() = runTest {
        val obsolete = CompletableDeferred<List<MobileHeatmapDto>>()
        val api = TestApi().apply { loadMobile = { listOf(mobile) } }
        withViewModel(api) { model ->
            try {
                runCurrent()
                model.selectOperator("Operator")
                api.loadMobile = { withContext(NonCancellable) { obsolete.await() } }
                model.selectPeriod(MeasurementPeriod.LAST_7_DAYS)
                runCurrent()
                assertEquals("Operator", model.uiState.value.selectedOperator)

                api.loadMobile = { throw IOException() }
                model.selectPeriod(MeasurementPeriod.LAST_24_HOURS)
                runCurrent()
                assertEquals("Operator", model.uiState.value.selectedOperator)
                assertTrue(model.uiState.value.mobile is HeatmapLayerState.Failed)

                api.loadMobile = { listOf(mobile) }
                model.loadHeatmap()
                runCurrent()
                obsolete.complete(emptyList())
                runCurrent()
                assertEquals("Operator", model.uiState.value.selectedOperator)
                assertEquals(MeasurementPeriod.LAST_24_HOURS, model.uiState.value.period)

                api.loadMobile = { listOf(mobile.copy(operator = null)) }
                model.selectPeriod(MeasurementPeriod.ALL_TIME)
                runCurrent()
                assertNull(model.uiState.value.selectedOperator)
                assertTrue(model.uiState.value.availableOperators.isEmpty())
            } finally {
                obsolete.complete(emptyList())
            }
        }
    }

    private suspend fun TestScope.withViewModel(
        api: TestApi,
        mode: AppModeStore = AppModeStore(),
        test: suspend TestScope.(HeatmapViewModel) -> Unit
    ) {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val source = DemoHeatmapSource(StandardTestDispatcher(testScheduler)) {
            "STR20-F1-185\t185\troom_001\nSTR20-F1-127\t127\troom_010"
        }
        val viewModel = HeatmapViewModel(HeatmapRepository(api), Clock.fixed(now, ZoneOffset.ofHours(9)), mode, source)
        try {
            test(viewModel)
        } finally {
            viewModel.viewModelScope.cancel()
            Dispatchers.resetMain()
        }
    }

    private class TestApi(private val waitForStatistics: suspend () -> Unit = {}) : ApiService {
        val wifiQueries = mutableListOf<Pair<String, String>>()
        val mobileQueries = mutableListOf<Pair<String, String>>()
        var loadWifi: suspend () -> List<WifiHeatmapDto> = { emptyList() }
        var loadMobile: suspend () -> List<MobileHeatmapDto> = { emptyList() }
        var loadRegions: suspend () -> List<AuditoriumMapRegionDto> = { emptyList() }
        var directoryCalls = 0
            private set

        override suspend fun getWifiHeatmap(from: String, to: String): List<WifiHeatmapDto> {
            wifiQueries += from to to
            waitForStatistics()
            return loadWifi()
        }

        override suspend fun getMobileHeatmap(from: String, to: String): List<MobileHeatmapDto> {
            mobileQueries += from to to
            waitForStatistics()
            return loadMobile()
        }

        override suspend fun getAuditoriumMapRegions(): List<AuditoriumMapRegionDto> {
            directoryCalls++
            return loadRegions()
        }
    }
}
