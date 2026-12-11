
package com.livesignalmap.mobile.ui.screens

import com.livesignalmap.mobile.data.AppMode
import com.livesignalmap.mobile.data.model.MobileHeatmapDto
import com.livesignalmap.mobile.data.model.WifiHeatmapDto
import com.livesignalmap.mobile.domain.model.MeasurementPeriod

data class HeatmapUiState(
    val period: MeasurementPeriod = MeasurementPeriod.LAST_30_DAYS,
    val wifi: HeatmapLayerState<WifiHeatmapDto> = HeatmapLayerState.Loading(),
    val mobile: HeatmapLayerState<MobileHeatmapDto> = HeatmapLayerState.Loading(),
    val directory: AuditoriumDirectoryState = AuditoriumDirectoryState.Loading(),
    val appMode: AppMode = AppMode.MAIN
) {
    val isLoading: Boolean
        get() = wifi is HeatmapLayerState.Loading || mobile is HeatmapLayerState.Loading
}

sealed interface HeatmapLayerState<out T> {
    val data: List<T>?

    data class Loading<T>(override val data: List<T>? = null) : HeatmapLayerState<T>
    data class Loaded<T>(override val data: List<T>) : HeatmapLayerState<T>
    data class Failed<T>(override val data: List<T>? = null) : HeatmapLayerState<T>
}
