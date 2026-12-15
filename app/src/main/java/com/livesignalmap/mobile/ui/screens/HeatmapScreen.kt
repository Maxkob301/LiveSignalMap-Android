package com.livesignalmap.mobile.ui.screens

import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.SignalCellularAlt
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.livesignalmap.mobile.R
import com.livesignalmap.mobile.data.AppMode
import com.livesignalmap.mobile.data.model.FloorPlan
import com.livesignalmap.mobile.data.model.FloorPlanKey
import com.livesignalmap.mobile.data.model.FloorRegion
import com.livesignalmap.mobile.domain.model.MobileHeatmapAggregate
import com.livesignalmap.mobile.domain.model.WifiHeatmapAggregate
import com.livesignalmap.mobile.domain.model.MeasurementPeriod
import com.livesignalmap.mobile.ui.components.MeasurementPeriodSelector
import com.livesignalmap.mobile.ui.components.InteractiveFloorPlan
import com.livesignalmap.mobile.ui.components.NetworkModeSelector
import com.livesignalmap.mobile.ui.components.MobileOperatorSelector
import com.livesignalmap.mobile.ui.components.HeatmapLegend
import com.livesignalmap.mobile.ui.components.SignalLoading
import com.livesignalmap.mobile.ui.components.SignalNotice
import com.livesignalmap.mobile.ui.components.SignalNoticeTone
import com.livesignalmap.mobile.ui.model.NetworkMode
import com.livesignalmap.mobile.ui.theme.SignalSpacing
import com.livesignalmap.mobile.ui.theme.LocalSignalColors
import java.util.Locale

@Composable
internal fun HeatmapScreen(
    modifier: Modifier = Modifier,
    heatmapViewModel: HeatmapViewModel,
    uiState: HeatmapUiState,
    plan: FloorPlan?,
    planLoading: Boolean,
    buildingLabel: String?,
    floors: List<FloorPlanKey>,
    onFloorSelected: (FloorPlanKey) -> Unit,
    selectedRegion: FloorRegion?,
    onRegionSelection: (FloorRegion?) -> Unit,
    onMeasureAuditorium: () -> Unit
) {
    var selectedNetworkMode by rememberSaveable { mutableStateOf(NetworkMode.WIFI) }
    val cameras = rememberSaveableStateHolder()
    var dismissedRegion by remember(plan?.key) { mutableStateOf<FloorRegion?>(null) }

    val floorState = remember(uiState, plan) { uiState.forPlan(plan) }
    val selectedRegionId = selectedRegion?.id
    val mapRegions = floorState.directory.mappings
    val wifiData = floorState.wifi.data.orEmpty()
    val mobileData = floorState.mobile.data.orEmpty()
    val activeLayer = if (selectedNetworkMode == NetworkMode.WIFI) floorState.wifi else floorState.mobile
    val displayedRegion = selectedRegion ?: dismissedRegion
    val changeSelection: (FloorRegion?) -> Unit = {
        dismissedRegion = if (it == null) selectedRegion else null
        onRegionSelection(it)
    }
    val qualityAnchors = remember(plan, mapRegions) {
        if (plan == null) emptyList() else floorQualityAnchors(plan, mapRegions)
    }
    val activeData = if (selectedNetworkMode == NetworkMode.WIFI) wifiData else mobileData
    val qualityMarkers = remember(qualityAnchors, activeData) {
        qualityAnchors.withQuality(activeData)
    }
    val displayedAuditoriumId = remember(displayedRegion?.id, mapRegions) {
        mapRegions.firstOrNull { it.regionId == displayedRegion?.id }?.auditoriumId
    }
    val selectedWifiData = remember(displayedAuditoriumId, wifiData) {
        wifiData.firstOrNull { it.auditoriumId == displayedAuditoriumId }
    }
    val selectedMobileData = remember(displayedAuditoriumId, mobileData) {
        mobileData.firstOrNull { it.auditoriumId == displayedAuditoriumId }
    }

    Column(
        modifier = modifier.padding(horizontal = SignalSpacing.Medium).padding(bottom = SignalSpacing.Small),
        verticalArrangement = Arrangement.spacedBy(SignalSpacing.Small)
    ) {
        BoxWithConstraints {
            HeatmapControls(
                location = if (plan != null && buildingLabel != null) {
                    stringResource(R.string.map_building_floor, buildingLabel, plan.key.floor)
                } else null,
                uiState = uiState,
                networkMode = selectedNetworkMode,
                stackFilters = maxWidth < 320.dp || LocalDensity.current.fontScale > 1.3f,
                onNetworkMode = { selectedNetworkMode = it },
                onPeriod = heatmapViewModel::selectPeriod,
                onOperator = heatmapViewModel::selectOperator,
                onRefresh = heatmapViewModel::loadHeatmap,
                modifier = Modifier.heightIn(max = maxHeight * 0.58f)
            )
        }
        if (plan != null && floors.size > 1) {
            FloorSwitcher(floors, plan.key, onFloorSelected)
        }
        Surface(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ) {
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val noticeHeight = maxHeight * 0.45f
                val compact = maxWidth < 320.dp || LocalDensity.current.fontScale > 1.25f
                val panelHeight = maxHeight * if (compact) 0.42f else 0.72f
                if (plan == null) {
                    Box(Modifier.fillMaxSize().padding(SignalSpacing.Medium), contentAlignment = Alignment.Center) {
                        if (planLoading) {
                            SignalLoading(stringResource(R.string.map_loading))
                        } else {
                            SignalNotice(stringResource(R.string.map_plan_unavailable), tone = SignalNoticeTone.ERROR)
                        }
                    }
                    return@BoxWithConstraints
                }
                var cardHeight by remember(plan.key) { mutableIntStateOf(0) }
                cameras.SaveableStateProvider(plan.key.navigationKey) {
                    InteractiveFloorPlan(
                        plan = plan,
                        modifier = Modifier.fillMaxSize().testTag("floor_plan"),
                        selectedRegionId = selectedRegionId,
                        bottomOcclusionPx = if (selectedRegion != null) cardHeight else 0,
                        qualityMarkers = qualityMarkers,
                        onRegionSelected = changeSelection
                    )
                }

                Column(
                    Modifier.fillMaxWidth().padding(SignalSpacing.Small)
                        .heightIn(max = noticeHeight).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(SignalSpacing.Small)
                ) {
                    val notice = floorState.directory.noticeFor(selectedRegionId)
                    if (notice != null) {
                        AuditoriumDirectoryMessage(notice, heatmapViewModel::loadAuditoriumDirectory)
                    } else if (floorState.directory is AuditoriumDirectoryState.Loaded && mapRegions.isEmpty()) {
                        SignalNotice(stringResource(R.string.map_floor_no_bindings))
                    }
                    HeatmapStatusPanel(activeLayer, showEmpty = mapRegions.isNotEmpty(), onRetry = heatmapViewModel::loadHeatmap)
                }

                key(plan.key) {
                    androidx.compose.animation.AnimatedVisibility(
                        visible = selectedRegion != null,
                        modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                            .onSizeChanged { cardHeight = it.height },
                        enter = slideInVertically { it } + fadeIn(),
                        exit = slideOutVertically { it } + fadeOut()
                    ) {
                        displayedRegion?.let { region ->
                            AuditoriumInfoPanel(
                                region = region,
                                hasBinding = displayedAuditoriumId != null,
                                wifiData = selectedWifiData,
                                mobileData = selectedMobileData,
                                wifiState = floorState.wifi,
                                mobileState = floorState.mobile,
                                onClose = { changeSelection(null) },
                                onMeasure = onMeasureAuditorium.takeIf { selectedRegionId == region.id },
                                modifier = Modifier.padding(SignalSpacing.Small).heightIn(max = panelHeight)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FloorSwitcher(
    floors: List<FloorPlanKey>,
    active: FloorPlanKey,
    onSelect: (FloorPlanKey) -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val orderedFloors = remember(floors) { floors.sortedBy { it.floor } }
    val label = stringResource(R.string.map_floor_label)
    val labelStyle = MaterialTheme.typography.labelLarge
    val textMeasurer = rememberTextMeasurer()
    Surface(
        modifier = Modifier.fillMaxWidth().testTag("floor_switcher"),
        shape = MaterialTheme.shapes.medium,
        color = colors.surfaceContainerHigh,
        border = BorderStroke(1.dp, colors.outlineVariant)
    ) {
        BoxWithConstraints(Modifier.padding(SignalSpacing.Tiny)) {
            val minimum = SignalSpacing.TouchTarget * orderedFloors.size
            val labelWidth = with(LocalDensity.current) {
                textMeasurer.measure(label, labelStyle, softWrap = false, maxLines = 1).size.width.toDp() +
                    SignalSpacing.Medium
            }
            val showLabel = maxWidth >= minimum + labelWidth
            val scroll = maxWidth < minimum
            val rowModifier = if (scroll) Modifier.horizontalScroll(rememberScrollState()) else Modifier.fillMaxWidth()
            Row(rowModifier.selectableGroup(), verticalAlignment = Alignment.CenterVertically) {
                if (showLabel) {
                    Text(
                        label,
                        Modifier.width(labelWidth).padding(start = SignalSpacing.Small),
                        style = labelStyle,
                        color = colors.onSurfaceVariant
                    )
                }
                for (floor in orderedFloors) {
                    val selected = floor == active
                    val description = stringResource(R.string.map_floor_accessibility, floor.floor)
                    val item = if (scroll) Modifier.width(SignalSpacing.TouchTarget) else Modifier.weight(1f)
                    Surface(
                        modifier = item,
                        shape = MaterialTheme.shapes.small,
                        color = if (selected) colors.primaryContainer else colors.surfaceContainerHigh,
                        contentColor = if (selected) colors.onPrimaryContainer else colors.onSurfaceVariant
                    ) {
                        Box(
                            Modifier.fillMaxWidth().heightIn(min = SignalSpacing.TouchTarget)
                                .clip(MaterialTheme.shapes.small)
                                .selectable(selected, role = Role.RadioButton, onClick = { if (!selected) onSelect(floor) })
                                .semantics { contentDescription = description },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                stringResource(R.string.map_floor_number, floor.floor),
                                modifier = Modifier.clearAndSetSemantics {},
                                style = MaterialTheme.typography.titleSmall
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HeatmapControls(
    location: String?,
    uiState: HeatmapUiState,
    networkMode: NetworkMode,
    stackFilters: Boolean,
    onNetworkMode: (NetworkMode) -> Unit,
    onPeriod: (MeasurementPeriod) -> Unit,
    onOperator: (String?) -> Unit,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier
) {
    var legendExpanded by rememberSaveable { mutableStateOf(false) }
    Column(
        modifier = modifier.verticalScroll(rememberScrollState()).padding(top = SignalSpacing.Tiny),
        verticalArrangement = Arrangement.spacedBy(SignalSpacing.Tiny)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    stringResource(R.string.map_heading),
                    modifier = Modifier.semantics { heading() },
                    style = MaterialTheme.typography.titleLarge
                )
                if (location != null) {
                    Text(location, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            val legendState = stringResource(
                if (legendExpanded) R.string.map_legend_expanded else R.string.map_legend_collapsed
            )
            IconToggleButton(
                checked = legendExpanded,
                onCheckedChange = { legendExpanded = it },
                modifier = Modifier.semantics { stateDescription = legendState }
            ) {
                Icon(Icons.Default.Info, contentDescription = stringResource(R.string.map_legend_title))
            }
            IconButton(onClick = onRefresh, enabled = !uiState.isLoading) {
                Icon(Icons.Default.Refresh, contentDescription = stringResource(R.string.map_refresh))
            }
        }
        if (uiState.appMode == AppMode.DEMO) {
            Text(
                stringResource(R.string.map_demo_notice),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary
            )
        }
        NetworkModeSelector(
            selectedMode = networkMode,
            onModeSelected = onNetworkMode,
            mobileWeight = if (stackFilters) 1.45f else 1f
        )
        if (networkMode == NetworkMode.WIFI) {
            MeasurementPeriodSelector(uiState.period, onPeriod)
        } else if (stackFilters) {
            Column(verticalArrangement = Arrangement.spacedBy(SignalSpacing.Tiny)) {
                MeasurementPeriodSelector(uiState.period, onPeriod)
                MobileOperatorSelector(uiState.availableOperators, uiState.selectedOperator, onOperator)
            }
        } else {
            Row(
                horizontalArrangement = Arrangement.spacedBy(SignalSpacing.Small),
                verticalAlignment = Alignment.CenterVertically
            ) {
                MeasurementPeriodSelector(uiState.period, onPeriod, Modifier.weight(1f))
                MobileOperatorSelector(
                    uiState.availableOperators, uiState.selectedOperator, onOperator, Modifier.weight(1f)
                )
            }
        }
        if (legendExpanded) HeatmapLegend()
    }
}

@Composable
private fun AuditoriumInfoPanel(
    region: FloorRegion,
    hasBinding: Boolean,
    wifiData: WifiHeatmapAggregate?,
    mobileData: MobileHeatmapAggregate?,
    wifiState: HeatmapLayerState<WifiHeatmapAggregate>,
    mobileState: HeatmapLayerState<MobileHeatmapAggregate>,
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
            modifier = Modifier.testTag("auditorium_card")
                .verticalScroll(rememberScrollState()).padding(SignalSpacing.Medium),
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
            if (!hasBinding) return@Column
            HorizontalDivider()
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val wifi: @Composable (Modifier) -> Unit = { columnModifier ->
                    NetworkStats(Icons.Default.Wifi, stringResource(R.string.measurement_wifi), columnModifier) {
                        CachedLayerNotice(wifiState)
                        if (wifiData != null && wifiData.measurementCount > 0) {
                            MapMetrics(
                                wifiData.medianDownloadSpeed, wifiData.medianUploadSpeed,
                                wifiData.medianLatencyMs, wifiData.measurementCount, wifiData.installationCount
                            )
                        } else {
                            NoMapMeasurements(wifiState)
                        }
                    }
                }
                val mobile: @Composable (Modifier) -> Unit = { columnModifier ->
                    NetworkStats(Icons.Default.SignalCellularAlt, stringResource(R.string.measurement_cellular), columnModifier) {
                        CachedLayerNotice(mobileState)
                        if (mobileData != null && mobileData.measurementCount > 0) {
                            mobileData.operator?.let { Text(it, style = MaterialTheme.typography.labelLarge) }
                            MapMetrics(
                                mobileData.medianDownloadSpeed, mobileData.medianUploadSpeed,
                                mobileData.medianLatencyMs, mobileData.measurementCount, mobileData.installationCount
                            )
                        } else {
                            NoMapMeasurements(mobileState)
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
private fun MapMetrics(download: Double?, upload: Double?, latency: Double?, count: Long, installations: Long) {
    val locale = LocalConfiguration.current.locales[0] ?: Locale.ROOT
    val noData = stringResource(R.string.measurement_no_data)
    val downloadText = download?.let { stringResource(R.string.map_speed_value, formatMeasurementValue(it, locale)) }
    val uploadText = upload?.let { stringResource(R.string.map_speed_value, formatMeasurementValue(it, locale)) }
    Column(verticalArrangement = Arrangement.spacedBy(SignalSpacing.Tiny)) {
        Text(stringResource(R.string.map_download, downloadText ?: noData), style = MaterialTheme.typography.bodyMedium)
        Text(stringResource(R.string.map_upload, uploadText ?: noData), style = MaterialTheme.typography.bodyMedium)
        Text(stringResource(R.string.map_ping, formatMeasurementLatency(latency, locale)), style = MaterialTheme.typography.bodySmall)
        Text(stringResource(R.string.map_count, count), style = MaterialTheme.typography.labelMedium)
        Text(stringResource(R.string.map_installations, installations), style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
private fun CachedLayerNotice(state: HeatmapLayerState<*>) {
    if (state.data == null) return
    val label = when (state) {
        is HeatmapLayerState.Loading -> R.string.map_updating
        is HeatmapLayerState.Failed -> R.string.map_update_failed
        is HeatmapLayerState.Loaded -> return
    }
    Text(
        stringResource(label),
        style = MaterialTheme.typography.bodySmall,
        color = if (state is HeatmapLayerState.Failed) MaterialTheme.colorScheme.error
            else LocalSignalColors.current.mutedOnTint
    )
}

@Composable
private fun NoMapMeasurements(state: HeatmapLayerState<*>) {
    val message = if (state.data != null) R.string.map_no_measurements else when (state) {
        is HeatmapLayerState.Loading -> R.string.map_loading
        is HeatmapLayerState.Failed -> R.string.map_load_failed
        is HeatmapLayerState.Loaded -> R.string.map_no_measurements
    }
    Text(
        stringResource(message),
        style = MaterialTheme.typography.bodySmall,
        color = LocalSignalColors.current.mutedOnTint
    )
}

@Composable
private fun HeatmapStatusPanel(state: HeatmapLayerState<*>, showEmpty: Boolean, onRetry: () -> Unit) {
    when (state) {
        is HeatmapLayerState.Loading -> {
            val label = if (state.data == null) R.string.map_loading else R.string.map_updating
            Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainer) {
                SignalLoading(stringResource(label), Modifier.padding(SignalSpacing.Medium))
            }
        }
        is HeatmapLayerState.Failed -> SignalNotice(
                stringResource(if (state.data == null) R.string.map_load_failed else R.string.map_update_failed),
                tone = SignalNoticeTone.ERROR,
                actionLabel = stringResource(R.string.auditorium_directory_retry),
                onAction = onRetry
            )
        is HeatmapLayerState.Loaded -> if (showEmpty && state.data.isEmpty()) SignalNotice(stringResource(R.string.map_empty_period))
    }
}
