package com.livesignalmap.mobile.ui.screens

import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.SignalCellularAlt
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.livesignalmap.mobile.R
import com.livesignalmap.mobile.data.model.FloorRegion
import com.livesignalmap.mobile.data.model.MobileHeatmapDto
import com.livesignalmap.mobile.data.model.WifiHeatmapDto
import com.livesignalmap.mobile.ui.components.InteractiveFloorPlan
import com.livesignalmap.mobile.ui.components.NetworkModeSelector
import com.livesignalmap.mobile.ui.components.ScreenHeading
import com.livesignalmap.mobile.ui.components.SignalLoading
import com.livesignalmap.mobile.ui.components.SignalNotice
import com.livesignalmap.mobile.ui.mapper.HeatmapColorMapper
import com.livesignalmap.mobile.ui.model.NetworkMode
import com.livesignalmap.mobile.ui.theme.SignalSpacing
import com.livesignalmap.mobile.ui.theme.LocalSignalColors

@Composable
fun HeatmapScreen(
    modifier: Modifier = Modifier,
    heatmapViewModel: HeatmapViewModel,
    regions: List<FloorRegion>,
    selectedRegion: FloorRegion?,
    onRegionSelection: (FloorRegion?) -> Unit,
    onMeasureAuditorium: () -> Unit
) {
    val uiState by heatmapViewModel.uiState.collectAsStateWithLifecycle()
    var selectedNetworkMode by rememberSaveable { mutableStateOf(NetworkMode.WIFI) }
    var displayedRegionId by rememberSaveable { mutableStateOf<String?>(null) }

    val selectedRegionId = selectedRegion?.id
    val mapRegions = uiState.directory.mappings
    val displayedRegion = remember(displayedRegionId, regions) {
        regions.firstOrNull { it.id == displayedRegionId }
    }
    val regionColors = remember(uiState.wifiData, uiState.mobileData, mapRegions, selectedNetworkMode) {
        when (selectedNetworkMode) {
            NetworkMode.WIFI -> HeatmapColorMapper.forWifi(uiState.wifiData, mapRegions)
            NetworkMode.MOBILE -> HeatmapColorMapper.forMobile(uiState.mobileData, mapRegions)
        }
    }
    val displayedAuditoriumId = remember(displayedRegion?.id, mapRegions) {
        mapRegions.firstOrNull { it.regionId == displayedRegion?.id }?.auditoriumId
    }
    val selectedWifiData = remember(displayedAuditoriumId, uiState.wifiData) {
        uiState.wifiData.firstOrNull { it.auditoriumId == displayedAuditoriumId }
    }
    val selectedMobileData = remember(displayedAuditoriumId, uiState.mobileData) {
        uiState.mobileData.filter { it.auditoriumId == displayedAuditoriumId }
    }

    Column(
        modifier = modifier.padding(horizontal = SignalSpacing.Large).padding(bottom = SignalSpacing.Medium),
        verticalArrangement = Arrangement.spacedBy(SignalSpacing.Medium)
    ) {
        ScreenHeading(
            title = stringResource(R.string.map_heading),
            subtitle = stringResource(R.string.map_building_floor),
            modifier = Modifier.padding(top = SignalSpacing.Large)
        )
        NetworkModeSelector(
            selectedMode = selectedNetworkMode,
            onModeSelected = { selectedNetworkMode = it }
        )

        Surface(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ) {
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val panelHeight = maxHeight * 0.72f
                val noticeHeight = maxHeight * 0.45f
                InteractiveFloorPlan(
                    regions = regions,
                    modifier = Modifier.fillMaxSize().testTag("floor_plan"),
                    selectedRegionId = selectedRegionId,
                    regionColors = regionColors,
                    onRegionSelected = { region ->
                        onRegionSelection(region)
                        if (region != null) displayedRegionId = region.id
                    }
                )

                Column(
                    Modifier.fillMaxWidth().padding(SignalSpacing.Small)
                        .heightIn(max = noticeHeight).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(SignalSpacing.Small)
                ) {
                    uiState.directory.noticeFor(selectedRegionId)?.let {
                        AuditoriumDirectoryMessage(it, heatmapViewModel::loadAuditoriumDirectory)
                    }
                    HeatmapStatusPanel(uiState.isLoading, uiState.error, heatmapViewModel::loadHeatmap)
                }

                androidx.compose.animation.AnimatedVisibility(
                    visible = selectedRegion != null,
                    modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth(),
                    enter = slideInVertically { it } + fadeIn(),
                    exit = slideOutVertically { it } + fadeOut()
                ) {
                    displayedRegion?.let { region ->
                        AuditoriumInfoPanel(
                            region = region,
                            wifiData = selectedWifiData,
                            mobileData = selectedMobileData,
                            onClose = { onRegionSelection(null) },
                            onMeasure = onMeasureAuditorium.takeIf { selectedRegionId == region.id },
                            modifier = Modifier.padding(SignalSpacing.Small).heightIn(max = panelHeight)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AuditoriumInfoPanel(
    region: FloorRegion,
    wifiData: WifiHeatmapDto?,
    mobileData: List<MobileHeatmapDto>,
    onClose: () -> Unit,
    onMeasure: (() -> Unit)?,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shadowElevation = SignalSpacing.Tiny
    ) {
        Column(
            modifier = Modifier.verticalScroll(rememberScrollState()).padding(SignalSpacing.Medium),
            verticalArrangement = Arrangement.spacedBy(SignalSpacing.Medium)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = region.number?.let { stringResource(R.string.map_room, it) }
                        ?: stringResource(R.string.measurement_unnamed_room),
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.titleLarge
                )
                IconButton(onClick = onClose) {
                    Icon(Icons.Default.Close, contentDescription = stringResource(R.string.map_close_room))
                }
            }
            onMeasure?.let {
                Button(onClick = it, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.measurement_open_for_auditorium))
                }
            }
            HorizontalDivider()
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val wifi: @Composable (Modifier) -> Unit = { columnModifier ->
                    NetworkStats(Icons.Default.Wifi, stringResource(R.string.measurement_wifi), columnModifier) {
                        if (wifiData != null && wifiData.measurementCount > 0) {
                            MapMetrics(wifiData.avgDownloadSpeed, wifiData.avgUploadSpeed, wifiData.avgPing)
                            Text("Замеров: ${wifiData.measurementCount}", style = MaterialTheme.typography.labelMedium)
                        } else {
                            NoMapMeasurements()
                        }
                    }
                }
                val mobile: @Composable (Modifier) -> Unit = { columnModifier ->
                    NetworkStats(Icons.Default.SignalCellularAlt, stringResource(R.string.measurement_cellular), columnModifier) {
                        if (mobileData.isEmpty()) NoMapMeasurements()
                        mobileData.forEach { measurement ->
                            Text(measurement.operator, style = MaterialTheme.typography.labelLarge)
                            MapMetrics(measurement.avgDownloadSpeed, measurement.avgUploadSpeed, measurement.avgPing)
                        }
                    }
                }
                if (maxWidth >= 320.dp && LocalDensity.current.fontScale <= 1.25f) {
                    Row(horizontalArrangement = Arrangement.spacedBy(SignalSpacing.Medium)) {
                        wifi(Modifier.weight(1f))
                        mobile(Modifier.weight(1f))
                    }
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(SignalSpacing.Large)) {
                        wifi(Modifier.fillMaxWidth())
                        mobile(Modifier.fillMaxWidth())
                    }
                }
            }
        }
    }
}

@Composable
private fun NetworkStats(
    icon: ImageVector,
    title: String,
    modifier: Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(modifier, shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.padding(SignalSpacing.Medium), verticalArrangement = Arrangement.spacedBy(SignalSpacing.Small)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(SignalSpacing.Small)
            ) {
                Icon(icon, contentDescription = null, modifier = Modifier.size(SignalSpacing.Icon), tint = MaterialTheme.colorScheme.primary)
                Text(title, style = MaterialTheme.typography.titleSmall)
            }
            content()
        }
    }
}

@Composable
private fun MapMetrics(download: Double?, upload: Double?, ping: Double?) {
    Column(verticalArrangement = Arrangement.spacedBy(SignalSpacing.Tiny)) {
        Text("↓ ${download ?: "—"} Мбит/с", style = MaterialTheme.typography.bodyMedium)
        Text("↑ ${upload ?: "—"} Мбит/с", style = MaterialTheme.typography.bodyMedium)
        Text("Ping: ${ping ?: "—"} мс", style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun NoMapMeasurements() {
    Text(
        stringResource(R.string.map_no_measurements),
        style = MaterialTheme.typography.bodySmall,
        color = LocalSignalColors.current.mutedOnTint
    )
}

@Composable
private fun HeatmapStatusPanel(isLoading: Boolean, error: String?, onRetry: () -> Unit) {
    if (isLoading) {
        Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainer) {
            SignalLoading("Загрузка измерений…", Modifier.padding(SignalSpacing.Medium))
        }
    } else if (error != null) {
        SignalNotice(
            "Не удалось загрузить измерения. Сервер недоступен. План этажа продолжает работать.",
            isError = true,
            actionLabel = stringResource(R.string.auditorium_directory_retry),
            onAction = onRetry
        )
    }
}
