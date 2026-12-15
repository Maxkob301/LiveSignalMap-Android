package com.livesignalmap.mobile.ui.screens

import android.util.Log
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.work.await
import com.livesignalmap.mobile.LiveSignalMapApplication
import com.livesignalmap.mobile.R
import com.livesignalmap.mobile.data.AppMode
import com.livesignalmap.mobile.data.FloorMapLoader
import com.livesignalmap.mobile.data.FloorPlanCatalog
import com.livesignalmap.mobile.data.FloorPlanLoadResult
import com.livesignalmap.mobile.data.model.AuditoriumMapRegionDto
import com.livesignalmap.mobile.data.model.FloorPlan
import com.livesignalmap.mobile.data.model.FloorPlanKey
import com.livesignalmap.mobile.data.model.FloorRegion
import com.livesignalmap.mobile.domain.model.NetworkState
import com.livesignalmap.mobile.ui.measurement.MeasurementViewModel
import com.livesignalmap.mobile.ui.components.SignalCard
import com.livesignalmap.mobile.ui.theme.LocalSignalColors
import com.livesignalmap.mobile.ui.theme.SignalSpacing
import com.livesignalmap.mobile.ui.statistics.StatisticsScreen
import com.livesignalmap.mobile.ui.statistics.StatisticsViewModel

private enum class MainTab {
    MAP,
    MEASUREMENTS,
    STATISTICS,
    SETTINGS
}

@Composable
fun MainScreen() {
    val application = LocalContext.current.applicationContext
            as LiveSignalMapApplication
    val heatmapViewModel: HeatmapViewModel = viewModel {
        HeatmapViewModel(appMode = application.appMode, demoSource = application.demoHeatmapSource)
    }
    val floorCatalog by produceState<FloorPlanLoadResult?>(null, application) {
        value = FloorMapLoader.loadCatalog(application).also { result ->
            result.errors.forEach { Log.e("FloorMapLoader", it.toString()) }
        }
    }
    val plans = remember(floorCatalog) { floorCatalog?.plans?.values?.toList().orEmpty() }

    val measurementViewModel: MeasurementViewModel = viewModel(
        factory = MeasurementViewModel.factory(
            repository = application.measurementRepository,
            speedTestService = application.speedTestService,
            networkMonitor = application.networkMonitor,
            metadataSource = application.measurementMetadataSource,
            campusLocationChecker = application.campusLocationChecker,
            appMode = application.appMode,
            mLabConsent = application.mLabConsent,
            mLabQuota = application.mLabMeasurementQuota,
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
        plans,
        heatmapViewModel,
        measurementViewModel,
        networkState,
        planLoading = floorCatalog == null,
        onModeSelected = application.appMode::select
    )
}

@Composable
internal fun MainScreen(
    plans: List<FloorPlan>,
    heatmapViewModel: HeatmapViewModel,
    measurementViewModel: MeasurementViewModel,
    networkState: NetworkState = NetworkState.UNKNOWN,
    planLoading: Boolean = false,
    onModeSelected: ((AppMode) -> Unit)? = null
) {
    var selectedTab by rememberSaveable { mutableStateOf(MainTab.MAP) }
    var requestedPlanKey by rememberSaveable { mutableStateOf(FloorPlanCatalog.defaultPlan.key.navigationKey) }
    var selectedRegionId by rememberSaveable { mutableStateOf<String?>(null) }
    val plan = activeFloorPlan(plans, requestedPlanKey, FloorPlanCatalog.defaultPlan.key)
    LaunchedEffect(plan?.key, requestedPlanKey) {
        val resolved = plan?.key?.navigationKey
        if (resolved != null && resolved != requestedPlanKey) {
            selectedRegionId = null
            requestedPlanKey = resolved
        }
    }
    val floors = remember(plans, plan?.key?.buildingKey) {
        plans.map { it.key }.filter { it.buildingKey == plan?.key?.buildingKey }.sortedByDescending { it.floor }
    }
    val heatmapState by heatmapViewModel.uiState.collectAsStateWithLifecycle()
    val regionsById = remember(plan) { plan?.regions.orEmpty().associateBy { it.id } }
    val mappings = heatmapViewModel.realAuditoriumMappings
    val mappingsByRegion = remember(mappings) {
        mappings.associateBy { it.regionId }
    }
    val selectedRegion = selectedRegionId?.let(regionsById::get)
    val resources = LocalResources.current
    val buildingName = resources.getString(R.string.map_building_stromynka)
    fun buildingLabel(key: FloorPlanKey): String =
        if (key.buildingKey == FloorPlanCatalog.defaultPlan.key.buildingKey) buildingName else key.buildingKey
    val locale = LocalConfiguration.current.locales[0]
    val auditoriumLabels = remember(plans, mappingsByRegion, buildingName, locale) {
        auditoriumLabels(plans, mappingsByRegion) { label, key ->
            resources.getString(R.string.measurement_auditorium_location, label, buildingLabel(key), key.floor)
        }
    }
    val selectedAuditorium = selectedRegion?.let {
        val selection = it.toAuditoriumSelection(mappingsByRegion[it.id])
        selection.copy(label = selection.auditoriumId?.let(auditoriumLabels::get) ?: selection.label)
    }
    val stateHolder = rememberSaveableStateHolder()
    val openMeasurements = { selectedTab = MainTab.MEASUREMENTS }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        bottomBar = {
            Column {
                HorizontalDivider()
                MainNavigation(selectedTab, onModeSelected != null, { selectedTab = it })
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
                        uiState = heatmapState,
                        plan = plan,
                        planLoading = planLoading,
                        buildingLabel = plan?.key?.let(::buildingLabel),
                        floors = floors,
                        onFloorSelected = { key ->
                            if (key != plan?.key) {
                                selectedRegionId = null
                                requestedPlanKey = key.navigationKey
                            }
                        },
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
                        appMode = heatmapState.appMode,
                        auditoriumLabels = auditoriumLabels,
                        directoryNotice = if (heatmapState.appMode == AppMode.MAIN) {
                            heatmapState.directory.noticeFor(selectedRegion?.id)
                        } else null,
                        onRetryDirectory = heatmapViewModel::loadAuditoriumDirectory,
                        onClearAuditorium = { selectedRegionId = null },
                        onChooseAuditorium = { selectedTab = MainTab.MAP },
                        onOpenStatistics = { selectedTab = MainTab.STATISTICS }
                    )
                }
                MainTab.STATISTICS -> {
                    val statistics = viewModel<StatisticsViewModel> {
                        StatisticsViewModel(measurementViewModel.measurementHistory)
                    }
                    StatisticsScreen(statistics, measurementViewModel, auditoriumLabels, openMeasurements, screenModifier)
                }
                MainTab.SETTINGS -> {
                    if (onModeSelected != null) {
                        SettingsScreen(screenModifier, heatmapState.appMode, onModeSelected, measurementViewModel)
                    }
                }
            }
        }
    }
}

@Composable
private fun MainNavigation(selectedTab: MainTab, showSettings: Boolean, onTab: (MainTab) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val itemColors = NavigationBarItemDefaults.colors(
        selectedIconColor = colors.onPrimary,
        selectedTextColor = LocalSignalColors.current.selectedNavigationLabel,
        indicatorColor = colors.primary,
        unselectedIconColor = colors.onSurfaceVariant,
        unselectedTextColor = colors.onSurfaceVariant
    )
    val density = LocalDensity.current
    val labelStyle = MaterialTheme.typography.labelMedium.copy(letterSpacing = 0.sp)
    val selectedLabelStyle = labelStyle.copy(fontWeight = FontWeight.SemiBold)
    val textMeasurer = rememberTextMeasurer()
    val destinations = buildList {
        add(Triple(MainTab.MAP, Icons.Default.Map, R.string.navigation_map))
        add(Triple(MainTab.MEASUREMENTS, Icons.Default.Speed, R.string.navigation_measurement))
        add(Triple(MainTab.STATISTICS, Icons.Default.BarChart, R.string.statistics_title))
        if (showSettings) add(Triple(MainTab.SETTINGS, Icons.Default.Settings, R.string.settings_title))
    }
    NavigationBar(containerColor = colors.surface, tonalElevation = 0.dp) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val labels = destinations.map { (_, _, labelRes) -> stringResource(labelRes) }
            val labelSizes = labels.map { label ->
                val regular = textMeasurer.measure(label, labelStyle, softWrap = false, maxLines = 1).size
                val selected = textMeasurer.measure(label, selectedLabelStyle, softWrap = false, maxLines = 1).size
                IntSize(maxOf(regular.width, selected.width), maxOf(regular.height, selected.height))
            }
            val itemSpacing = SignalSpacing.Small
            val available = constraints.maxWidth - with(density) { itemSpacing.roundToPx() } * (labels.size - 1)
            // Reserve room for the Material active indicator and the full single-line label.
            val minWidths = with(density) {
                labelSizes.map { maxOf(64.dp.roundToPx(), it.width + itemSpacing.roundToPx()) }
            }
            val required = minWidths.sum()
            val compact = required > available
            val equalWidth = available / labels.size
            val useEqualWidths = compact || minWidths.all { it <= equalWidth }
            val labelHeight = with(density) { labelSizes.maxOf { it.height }.toDp() }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(itemSpacing),
                verticalAlignment = Alignment.CenterVertically
            ) navigationRow@{
                destinations.forEachIndexed { index, (tab, icon, _) ->
                    val label = labels[index]
                    val selected = selectedTab == tab
                    val slot = if (useEqualWidths) {
                        Modifier.weight(1f)
                    } else {
                        val surplus = available - required
                        val extraPixel = if (index < surplus % labels.size) 1 else 0
                        val width = minWidths[index] + surplus / labels.size + extraPixel
                        Modifier.width(with(density) { width.toDp() })
                    }
                    Box(slot) {
                        this@navigationRow.NavigationBarItem(
                            modifier = Modifier.fillMaxWidth(),
                            selected = selected,
                            onClick = { onTab(tab) },
                            icon = {
                                Icon(
                                    icon,
                                    contentDescription = label.takeIf { compact },
                                    modifier = Modifier.size(SignalSpacing.Icon).testTag("main_navigation_icon")
                                )
                            },
                            label = if (compact) null else {
                                {
                                    Box(Modifier.heightIn(min = labelHeight), contentAlignment = Alignment.Center) {
                                        Text(
                                            label,
                                            style = if (selected) selectedLabelStyle else labelStyle,
                                            maxLines = 1
                                        )
                                    }
                                }
                            },
                            colors = itemColors
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsScreen(
    modifier: Modifier,
    mode: AppMode,
    onModeSelected: (AppMode) -> Unit,
    measurementViewModel: MeasurementViewModel
) {
    val label = stringResource(R.string.settings_demo_mode)
    val consentRemembered by measurementViewModel.mLabConsentRemembered.collectAsStateWithLifecycle()
    var showTerms by rememberSaveable { mutableStateOf(false) }
    if (showTerms) MLabConsentDialog(onDismiss = { showTerms = false })

    Column(
        modifier = modifier.verticalScroll(rememberScrollState()).padding(SignalSpacing.Medium),
        verticalArrangement = Arrangement.spacedBy(SignalSpacing.Medium)
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(SignalSpacing.Medium),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(label, Modifier.weight(1f))
            Switch(
                checked = mode == AppMode.DEMO,
                onCheckedChange = { onModeSelected(if (it) AppMode.DEMO else AppMode.MAIN) },
                modifier = Modifier.semantics { contentDescription = label }
            )
        }
        SignalCard {
            TextButton(onClick = { showTerms = true }) { Text(stringResource(R.string.mlab_view_terms)) }
            if (consentRemembered) {
                Text(stringResource(R.string.mlab_revocation_effect))
                TextButton(onClick = measurementViewModel::revokeMLabConsent) {
                    Text(stringResource(R.string.mlab_revoke_consent))
                }
            } else {
                Text(stringResource(R.string.mlab_no_remembered_consent))
            }
        }
    }
}

internal data class AuditoriumSelection(val auditoriumId: Long?, val label: String?)

private fun FloorRegion.toAuditoriumSelection(mapping: AuditoriumMapRegionDto?) = AuditoriumSelection(
    auditoriumId = mapping?.auditoriumId,
    label = number?.takeIf { it.isNotBlank() } ?: mapping?.roomCode?.takeIf { it.isNotBlank() }
)
