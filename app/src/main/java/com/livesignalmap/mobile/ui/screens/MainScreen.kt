package com.livesignalmap.mobile.ui.screens

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.work.await
import com.livesignalmap.mobile.LiveSignalMapApplication
import com.livesignalmap.mobile.data.FloorMapLoader
import com.livesignalmap.mobile.data.model.AuditoriumMapRegionDto
import com.livesignalmap.mobile.data.model.FloorRegion
import com.livesignalmap.mobile.ui.measurement.MeasurementViewModel

private enum class MainTab {
    MAP,
    MEASUREMENTS
}

@Composable
fun MainScreen() {
    val heatmapViewModel: HeatmapViewModel = viewModel()

    val application = LocalContext.current.applicationContext
            as LiveSignalMapApplication
    val regions = remember(application) { FloorMapLoader.loadRegions(application) }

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

    MainScreen(regions, heatmapViewModel, measurementViewModel)
}

@Composable
internal fun MainScreen(
    regions: List<FloorRegion>,
    heatmapViewModel: HeatmapViewModel,
    measurementViewModel: MeasurementViewModel
) {
    var selectedTab by rememberSaveable { mutableStateOf(MainTab.MAP) }
    var selectedRegionId by rememberSaveable { mutableStateOf<String?>(null) }
    val heatmapState by heatmapViewModel.uiState.collectAsStateWithLifecycle()
    val regionsById = remember(regions) { regions.associateBy { it.id } }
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
            NavigationBar {
                NavigationBarItem(
                    selected = selectedTab == MainTab.MAP,
                    onClick = {
                        selectedTab = MainTab.MAP
                    },
                    icon = {
                        Icon(
                            imageVector = Icons.Default.Map,
                            contentDescription = null
                        )
                    },
                    label = {
                        Text("Карта")
                    }
                )

                NavigationBarItem(
                    selected = selectedTab == MainTab.MEASUREMENTS,
                    onClick = openMeasurements,
                    icon = {
                        Icon(
                            imageVector = Icons.Default.Speed,
                            contentDescription = null
                        )
                    },
                    label = {
                        Text("Измерения")
                    }
                )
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
                        regions = regions,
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
                        auditoriumLabels = auditoriumLabels,
                        directoryNotice = heatmapState.directory.noticeFor(selectedRegion?.id),
                        onRetryDirectory = heatmapViewModel::loadAuditoriumDirectory,
                        onClearAuditorium = { selectedRegionId = null }
                    )
                }
            }
        }
    }
}

internal data class AuditoriumSelection(val auditoriumId: Long?, val label: String?)

private fun FloorRegion.toAuditoriumSelection(mapping: AuditoriumMapRegionDto?) = AuditoriumSelection(
    auditoriumId = mapping?.auditoriumId,
    label = number?.takeIf { it.isNotBlank() } ?: mapping?.roomCode?.takeIf { it.isNotBlank() }
)
