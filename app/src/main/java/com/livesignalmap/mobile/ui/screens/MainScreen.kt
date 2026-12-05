package com.livesignalmap.mobile.ui.screens

import android.util.Log
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.work.await
import com.livesignalmap.mobile.LiveSignalMapApplication
import com.livesignalmap.mobile.R
import com.livesignalmap.mobile.data.FloorMapLoader
import com.livesignalmap.mobile.data.FloorPlanCatalog
import com.livesignalmap.mobile.data.FloorPlanLoadResult
import com.livesignalmap.mobile.data.model.AuditoriumMapRegionDto
import com.livesignalmap.mobile.data.model.FloorPlan
import com.livesignalmap.mobile.data.model.FloorRegion
import com.livesignalmap.mobile.domain.model.NetworkState
import com.livesignalmap.mobile.ui.measurement.MeasurementViewModel
import com.livesignalmap.mobile.ui.statistics.StatisticsScreen
import com.livesignalmap.mobile.ui.statistics.StatisticsViewModel

private enum class MainTab {
    MAP,
    MEASUREMENTS,
    STATISTICS
}

@Composable
fun MainScreen() {
    val heatmapViewModel: HeatmapViewModel = viewModel()

    val application = LocalContext.current.applicationContext
            as LiveSignalMapApplication
    val floorCatalog by produceState<FloorPlanLoadResult?>(null, application) {
        value = FloorMapLoader.loadCatalog(application).also { result ->
            result.errors.forEach { Log.e("FloorMapLoader", it.toString()) }
        }
    }

    val measurementViewModel: MeasurementViewModel = viewModel(
        factory = MeasurementViewModel.factory(
            repository = application.measurementRepository,
            speedTestService = application.speedTestService,
            networkMonitor = application.networkMonitor,
            metadataSource = application.measurementMetadataSource,
            campusLocationChecker = application.campusLocationChecker,
            enqueueMeasurementRetry = { measurement ->
                val failure = measurement.syncFailure
                if (failure != null && application.measurementSynchronizer.requeue(measurement.id, failure)) {
                    application.measurementSyncWork.enqueue().await()
                }
            }
        )
    )

    val networkState by application.networkMonitor.networkState.collectAsStateWithLifecycle()
    MainScreen(
        floorCatalog?.plans?.get(FloorPlanCatalog.defaultPlan.key),
        heatmapViewModel,
        measurementViewModel,
        networkState,
        planLoading = floorCatalog == null
    )
}

@Composable
internal fun MainScreen(
    plan: FloorPlan?,
    heatmapViewModel: HeatmapViewModel,
    measurementViewModel: MeasurementViewModel,
    networkState: NetworkState = NetworkState.UNKNOWN,
    planLoading: Boolean = false
) {
    var selectedTab by rememberSaveable { mutableStateOf(MainTab.MAP) }
    var selectedRegionId by rememberSaveable { mutableStateOf<String?>(null) }
    val heatmapState by heatmapViewModel.uiState.collectAsStateWithLifecycle()
    val regionsById = remember(plan) { plan?.regions.orEmpty().associateBy { it.id } }
    val mappings = heatmapState.directory.mappings
    val mappingsByRegion = remember(mappings) {
        mappings.associateBy { it.regionId }
    }
    val selectedRegion = selectedRegionId?.let(regionsById::get)
    val selectedAuditorium = selectedRegion?.let { it.toAuditoriumSelection(mappingsByRegion[it.id]) }
    val auditoriumLabels = remember(regionsById, mappingsByRegion) {
        mappingsByRegion.values.mapNotNull { mapping ->
            regionsById[mapping.regionId]?.toAuditoriumSelection(mapping)?.label
                ?.let { label -> mapping.auditoriumId to label }
        }.toMap()
    }
    val stateHolder = rememberSaveableStateHolder()
    val openMeasurements = { selectedTab = MainTab.MEASUREMENTS }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        bottomBar = {
            Column {
                HorizontalDivider()
                MainNavigation(selectedTab, { selectedTab = it })
            }
        }
    ) { innerPadding ->
        val screenModifier = Modifier
            .fillMaxSize()
            .padding(innerPadding)

        stateHolder.SaveableStateProvider(
            key = selectedTab.name
        ) {
            when (selectedTab) {
                MainTab.MAP -> {
                    HeatmapScreen(
                        modifier = screenModifier,
                        heatmapViewModel = heatmapViewModel,
                        plan = plan,
                        planLoading = planLoading,
                        selectedRegion = selectedRegion,
                        onRegionSelection = { selectedRegionId = it?.id },
                        onMeasureAuditorium = openMeasurements
                    )
                }

                MainTab.MEASUREMENTS -> {
                    MeasurementScreen(
                        viewModel = measurementViewModel,
                        modifier = screenModifier,
                        auditorium = selectedAuditorium,
                        networkState = networkState,
                        auditoriumLabels = auditoriumLabels,
                        directoryNotice = heatmapState.directory.noticeFor(selectedRegion?.id),
                        onRetryDirectory = heatmapViewModel::loadAuditoriumDirectory,
                        onClearAuditorium = { selectedRegionId = null }
                    )
                }
                MainTab.STATISTICS -> {
                    val statistics = viewModel<StatisticsViewModel> {
                        StatisticsViewModel(measurementViewModel.measurementHistory)
                    }
                    StatisticsScreen(statistics, measurementViewModel, auditoriumLabels, openMeasurements, screenModifier)
                }
            }
        }
    }
}

@Composable
private fun MainNavigation(selectedTab: MainTab, onTab: (MainTab) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val itemColors = NavigationBarItemDefaults.colors(
        selectedIconColor = colors.onPrimaryContainer,
        selectedTextColor = colors.onSurface,
        indicatorColor = colors.primaryContainer,
        unselectedIconColor = colors.onSurfaceVariant,
        unselectedTextColor = colors.onSurfaceVariant
    )
    NavigationBar(containerColor = colors.surface) {
        NavigationBarItem(
            selected = selectedTab == MainTab.MAP,
            onClick = { onTab(MainTab.MAP) },
            icon = { Icon(Icons.Default.Map, contentDescription = null) },
            label = { Text("Карта") },
            colors = itemColors
        )
        NavigationBarItem(
            selected = selectedTab == MainTab.MEASUREMENTS,
            onClick = { onTab(MainTab.MEASUREMENTS) },
            icon = { Icon(Icons.Default.Speed, contentDescription = null) },
            label = { Text("Измерения") },
            colors = itemColors
        )
        NavigationBarItem(
            selected = selectedTab == MainTab.STATISTICS,
            onClick = { onTab(MainTab.STATISTICS) },
            icon = { Icon(Icons.Default.BarChart, contentDescription = null) },
            label = { Text(stringResource(R.string.statistics_title)) },
            colors = itemColors
        )
    }
}

internal data class AuditoriumSelection(val auditoriumId: Long?, val label: String?)

private fun FloorRegion.toAuditoriumSelection(mapping: AuditoriumMapRegionDto?) = AuditoriumSelection(
    auditoriumId = mapping?.auditoriumId,
    label = number?.takeIf { it.isNotBlank() } ?: mapping?.roomCode?.takeIf { it.isNotBlank() }
)
