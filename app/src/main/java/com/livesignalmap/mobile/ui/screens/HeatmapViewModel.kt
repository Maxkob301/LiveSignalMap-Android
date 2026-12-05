package com.livesignalmap.mobile.ui.screens

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.livesignalmap.mobile.data.model.MobileHeatmapDto
import com.livesignalmap.mobile.data.model.WifiHeatmapDto
import com.livesignalmap.mobile.data.repository.HeatmapRepository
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
    private val clock: Clock = Clock.systemUTC()
) : ViewModel() {
    private var loadJob: Job? = null
    private var directoryJob: Job? = null
    private var generation = 0L
    private val wifiCache = mutableMapOf<MeasurementPeriod, List<WifiHeatmapDto>>()
    private val mobileCache = mutableMapOf<MeasurementPeriod, List<MobileHeatmapDto>>()
    private val _uiState = MutableStateFlow(HeatmapUiState())

    val uiState: StateFlow<HeatmapUiState> = _uiState.asStateFlow()

    init {
        loadAuditoriumDirectory()
        loadHeatmap()
    }

    fun loadHeatmap() {
        if (loadJob?.isCompleted == false) return
        requestPeriod(_uiState.value.period)
    }

    fun selectPeriod(period: MeasurementPeriod) {
        if (period != _uiState.value.period) requestPeriod(period)
    }

    private fun requestPeriod(period: MeasurementPeriod) {
        val request = ++generation
        loadJob?.cancel()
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
                if (generation == request) {
                    if (result is HeatmapLayerState.Loaded) wifiCache[period] = result.data
                    _uiState.update { it.copy(wifi = result) }
                }
            }
            launch {
                val result = fetch(previousMobile) { repository.getMobileHeatmap(interval) }
                if (generation == request) {
                    if (result is HeatmapLayerState.Loaded) mobileCache[period] = result.data
                    _uiState.update { it.copy(mobile = result) }
                }
            }
        }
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
        if (directoryJob?.isCompleted == false) return
        directoryJob = viewModelScope.launch {
            val previous = _uiState.value.directory
            _uiState.update { it.copy(directory = AuditoriumDirectoryState.Loading(previous.mappings)) }
            val directory = try {
                AuditoriumDirectoryState.Loaded(repository.getAuditoriumMapRegions())
            } catch (e: CancellationException) {
                _uiState.update { it.copy(directory = previous) }
                throw e
            } catch (_: Exception) {
                AuditoriumDirectoryState.Failed(previous.mappings)
            }
            _uiState.update { it.copy(directory = directory) }
        }
    }
}
