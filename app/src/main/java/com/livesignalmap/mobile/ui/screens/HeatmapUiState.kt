
package com.livesignalmap.mobile.ui.screens

import com.livesignalmap.mobile.data.AppMode
import com.livesignalmap.mobile.domain.model.MobileHeatmapAggregate
import com.livesignalmap.mobile.domain.model.WifiHeatmapAggregate
import com.livesignalmap.mobile.domain.model.MeasurementPeriod

data class HeatmapUiState(
    val period: MeasurementPeriod = MeasurementPeriod.LAST_30_DAYS,
    val wifi: HeatmapLayerState<WifiHeatmapAggregate> = HeatmapLayerState.Loading(),
    val mobile: HeatmapLayerState<MobileHeatmapAggregate> = HeatmapLayerState.Loading(),
    val directory: AuditoriumDirectoryState = AuditoriumDirectoryState.Loading(),
    val appMode: AppMode = AppMode.MAIN,
    val selectedOperator: String? = null
) {
    val availableOperators: List<String>
        get() = mobile.data.orEmpty().mapNotNull { it.operator }.distinct().sorted()

    val isLoading: Boolean
        get() = wifi is HeatmapLayerState.Loading || mobile is HeatmapLayerState.Loading
}

sealed interface HeatmapLayerState<out T> {
    val data: List<T>?

    data class Loading<T>(override val data: List<T>? = null) : HeatmapLayerState<T>
    data class Loaded<T>(override val data: List<T>) : HeatmapLayerState<T>
    data class Failed<T>(override val data: List<T>? = null) : HeatmapLayerState<T>
}
