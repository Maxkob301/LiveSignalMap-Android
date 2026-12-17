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
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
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
    val unmonitoredRegionIds = remember(plan, floorState.directory) {
        floorState.directory.unmonitoredRegionIds(plan)
    }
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
    val selectedData = remember(displayedAuditoriumId, activeData) {
        activeData.firstOrNull { it.auditoriumId == displayedAuditoriumId }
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
                val compact = maxWidth < 320.dp || LocalDensity.current.fontScale > 1.25f
                val panelHeight = maxHeight * if (compact) 0.60f else 0.73f
                val noticeHeight = when {
                    selectedRegion == null -> maxHeight * 0.45f
                    compact -> maxHeight * 0.30f
                    else -> maxHeight * 0.22f
                }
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
                        unmonitoredRegionIds = unmonitoredRegionIds,
                        onRegionSelected = changeSelection
                    )
                }

                Column(
                    Modifier.fillMaxWidth().padding(SignalSpacing.Small)
                        .heightIn(max = noticeHeight).testTag("floor_status_panel")
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(SignalSpacing.Small)
                ) {
                    when (val notice = floorState.directory.noticeFor(selectedRegionId)) {
                        AuditoriumDirectoryNotice.MISSING -> Unit
                        null -> if (floorState.directory is AuditoriumDirectoryState.Loaded && mapRegions.isEmpty()) {
                            SignalNotice(stringResource(R.string.map_floor_no_bindings))
                        }
                        else -> AuditoriumDirectoryMessage(notice, heatmapViewModel::loadAuditoriumDirectory)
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
                                location = stringResource(R.string.map_building_floor, buildingLabel ?: plan.key.buildingKey, plan.key.floor),
                                networkMode = selectedNetworkMode,
                                onNetworkMode = { selectedNetworkMode = it },
                                period = uiState.period,
                                operator = uiState.selectedOperator,
                                data = selectedData,
                                layer = activeLayer,
                                directoryNotice = floorState.directory.noticeFor(region.id),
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
            modifier = Modifier.testTag("map_network_selector"),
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
