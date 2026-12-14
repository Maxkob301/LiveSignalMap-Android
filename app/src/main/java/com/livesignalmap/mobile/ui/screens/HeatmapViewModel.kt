package com.livesignalmap.mobile.ui.screens

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.livesignalmap.mobile.data.AppMode
import com.livesignalmap.mobile.data.AppModeStore
import com.livesignalmap.mobile.domain.model.MobileHeatmapAggregate
import com.livesignalmap.mobile.domain.model.WifiHeatmapAggregate
import com.livesignalmap.mobile.data.repository.HeatmapRepository
import com.livesignalmap.mobile.data.repository.DemoHeatmapSource
import com.livesignalmap.mobile.domain.model.MeasurementPeriod
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Clock

class HeatmapViewModel(
    private val repository: HeatmapRepository = HeatmapRepository(),
    private val clock: Clock = Clock.systemUTC(),
    private val appMode: AppModeStore = AppModeStore(),
    private val demoSource: DemoHeatmapSource? = null
) : ViewModel() {
    private var loadJob: Job? = null
    private var directoryJob: Job? = null
    private var generation = 0L
    private val periods = mutableMapOf<AppMode, MeasurementPeriod>()
    private val operators = mutableMapOf<AppMode, String?>()
    private val wifiCache = mutableMapOf<MeasurementPeriod, List<WifiHeatmapAggregate>>()
    private val mobileCache = mutableMapOf<MeasurementPeriod, List<MobileHeatmapAggregate>>()
    private var activeSelection = appMode.selection.value
    private var realDirectory: AuditoriumDirectoryState = AuditoriumDirectoryState.Loading()
    internal val realAuditoriumMappings get() = realDirectory.mappings
    private val _uiState = MutableStateFlow(HeatmapUiState(appMode = activeSelection.mode))

    val uiState: StateFlow<HeatmapUiState> = _uiState.asStateFlow()

    init {
        loadMap()
        viewModelScope.launch {
            appMode.selection.collect { selection ->
                if (selection === activeSelection) return@collect
                operators[activeSelection.mode] = _uiState.value.selectedOperator
                activeSelection = selection
                loadJob?.cancel()
                directoryJob?.cancel()
                loadJob = null
                directoryJob = null
                val period = periods[selection.mode] ?: MeasurementPeriod.LAST_30_DAYS
                _uiState.value = if (selection.mode == AppMode.DEMO) {
                    HeatmapUiState(period = period, appMode = AppMode.DEMO, selectedOperator = operators[AppMode.DEMO])
                } else {
                    HeatmapUiState(
                        period = period,
                        wifi = HeatmapLayerState.Loading(wifiCache[period]),
                        mobile = HeatmapLayerState.Loading(mobileCache[period]),
                        directory = realDirectory,
                        selectedOperator = operators[AppMode.MAIN]
                    )
                }
                loadMap()
            }
        }
    }

    private fun loadMap() {
        if (activeSelection.mode == AppMode.MAIN) loadAuditoriumDirectory()
        loadHeatmap()
    }

    fun loadHeatmap() {
        if (loadJob?.isCompleted == false) return
        requestPeriod(_uiState.value.period)
    }

    fun selectPeriod(period: MeasurementPeriod) {
        if (period != _uiState.value.period) requestPeriod(period)
    }

    fun selectOperator(operator: String?) {
        _uiState.update { state ->
            if (operator == null || operator in state.availableOperators) {
                state.copy(selectedOperator = operator)
            } else {
                state
            }
        }
    }

    private fun requestPeriod(period: MeasurementPeriod) {
        val selection = activeSelection
        if (selection !== appMode.selection.value) return
        periods[selection.mode] = period
        val request = ++generation
        loadJob?.cancel()
        if (selection.mode == AppMode.DEMO) {
            _uiState.update { HeatmapUiState(period = period, appMode = AppMode.DEMO, selectedOperator = it.selectedOperator) }
            loadJob = viewModelScope.launch {
                val snapshot = try {
                    checkNotNull(demoSource).load(period)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
                if (selection === appMode.selection.value && generation == request) {
                    _uiState.update {
                        if (snapshot == null) {
                            it.copy(wifi = HeatmapLayerState.Failed(), mobile = HeatmapLayerState.Failed(),
                                directory = AuditoriumDirectoryState.Failed(emptyList()))
                        } else {
                            it.withMobileResult(HeatmapLayerState.Loaded(snapshot.mobile)).copy(
                                wifi = HeatmapLayerState.Loaded(snapshot.wifi),
                                directory = AuditoriumDirectoryState.Loaded(snapshot.directory))
                        }
                    }
                }
            }
            return
        }
        val interval = period.endingAt(clock.instant())
        val previousWifi = wifiCache[period]
        val previousMobile = mobileCache[period]
        _uiState.update {
            it.copy(period = period, wifi = HeatmapLayerState.Loading(previousWifi),
                mobile = HeatmapLayerState.Loading(previousMobile))
        }
        loadJob = viewModelScope.launch {
            launch {
                val result = fetch(previousWifi) { repository.getWifiHeatmap(interval) }
                if (selection === appMode.selection.value && generation == request) {
                    if (result is HeatmapLayerState.Loaded) wifiCache[period] = result.data
                    _uiState.update { it.copy(wifi = result) }
                }
            }
            launch {
                val result = fetch(previousMobile) { repository.getMobileHeatmap(interval) }
                if (selection === appMode.selection.value && generation == request) {
                    if (result is HeatmapLayerState.Loaded) mobileCache[period] = result.data
                    _uiState.update { it.withMobileResult(result) }
                }
            }
        }
    }

    private fun HeatmapUiState.withMobileResult(result: HeatmapLayerState<MobileHeatmapAggregate>): HeatmapUiState {
        val operator = if (result is HeatmapLayerState.Loaded && result.data.none { it.operator == selectedOperator }) {
            null
        } else {
            selectedOperator
        }
        return copy(mobile = result, selectedOperator = operator)
    }

    private suspend fun <T> fetch(
        previous: List<T>?,
        load: suspend () -> List<T>
    ): HeatmapLayerState<T> = try {
        HeatmapLayerState.Loaded(load())
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        HeatmapLayerState.Failed(previous)
    }

    fun loadAuditoriumDirectory() {
        val selection = activeSelection
        if (selection !== appMode.selection.value) return
        if (selection.mode == AppMode.DEMO) {
            loadHeatmap()
            return
        }
        if (directoryJob?.isCompleted == false) return
        directoryJob = viewModelScope.launch {
            val previous = realDirectory
            _uiState.update { it.copy(directory = AuditoriumDirectoryState.Loading(previous.mappings)) }
            val directory = try {
                AuditoriumDirectoryState.Loaded(repository.getAuditoriumMapRegions())
            } catch (e: CancellationException) {
                if (selection === appMode.selection.value) {
                    _uiState.update { it.copy(directory = previous) }
                }
                throw e
            } catch (_: Exception) {
                AuditoriumDirectoryState.Failed(previous.mappings)
            }
            if (selection === appMode.selection.value) {
                realDirectory = directory
                _uiState.update { it.copy(directory = directory) }
            }
        }
    }
}
