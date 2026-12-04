package com.livesignalmap.mobile.ui.screens

import androidx.lifecycle.viewModelScope
import com.livesignalmap.mobile.data.model.AuditoriumMapRegionDto
import com.livesignalmap.mobile.data.model.MobileHeatmapDto
import com.livesignalmap.mobile.data.model.WifiHeatmapDto
import com.livesignalmap.mobile.data.network.ApiService
import com.livesignalmap.mobile.data.repository.HeatmapRepository
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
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

@OptIn(ExperimentalCoroutinesApi::class)
class HeatmapViewModelTest {
    private val regions = listOf(
        AuditoriumMapRegionDto(42L, "STR20-F1-185", "room_001"),
        AuditoriumMapRegionDto(77L, "STR20-F1-127", "room_010")
    )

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

    private suspend fun TestScope.withViewModel(
        api: TestApi,
        test: suspend TestScope.(HeatmapViewModel) -> Unit
    ) {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val viewModel = HeatmapViewModel(HeatmapRepository(api))
        try {
            test(viewModel)
        } finally {
            viewModel.viewModelScope.cancel()
            Dispatchers.resetMain()
        }
    }

    private class TestApi(private val waitForStatistics: suspend () -> Unit = {}) : ApiService {
        var loadRegions: suspend () -> List<AuditoriumMapRegionDto> = { emptyList() }
        var directoryCalls = 0
            private set

        override suspend fun getWifiHeatmap(from: String, to: String): List<WifiHeatmapDto> {
            waitForStatistics()
            return emptyList()
        }

        override suspend fun getMobileHeatmap(from: String, to: String): List<MobileHeatmapDto> {
            waitForStatistics()
            return emptyList()
        }

        override suspend fun getAuditoriumMapRegions(): List<AuditoriumMapRegionDto> {
            directoryCalls++
            return loadRegions()
        }
    }
}
