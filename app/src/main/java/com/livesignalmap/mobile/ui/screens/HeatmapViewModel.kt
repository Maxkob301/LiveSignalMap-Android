
package com.livesignalmap.mobile.ui.screens

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.livesignalmap.mobile.data.repository.HeatmapRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope

class HeatmapViewModel(
    private val repository: HeatmapRepository = HeatmapRepository()
) : ViewModel() {
    private var loadJob: Job? = null
    private var directoryJob: Job? = null

    private val _uiState = MutableStateFlow(
        HeatmapUiState(isLoading = true)
    )

    val uiState: StateFlow<HeatmapUiState> = _uiState.asStateFlow()

    init {
        loadHeatmap()
    }

    fun loadHeatmap() {
        loadAuditoriumDirectory()
        if (loadJob?.isCompleted == false) return
        loadJob = viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, error = null) }

            supervisorScope {
                val wifiDeferred = async {
                    try {
                        repository.getWifiHeatmap()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        emptyList()
                    }
                }

                val mobileDeferred = async {
                    try {
                        repository.getMobileHeatmap()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        emptyList()
                    }
                }

                val wifi = wifiDeferred.await()
                val mobile = mobileDeferred.await()

                _uiState.update { it.copy(isLoading = false, wifiData = wifi, mobileData = mobile) }
            }
        }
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
