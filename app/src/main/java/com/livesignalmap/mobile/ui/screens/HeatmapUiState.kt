
package com.livesignalmap.mobile.ui.screens

import com.livesignalmap.mobile.data.model.MobileHeatmapDto
import com.livesignalmap.mobile.data.model.WifiHeatmapDto

data class HeatmapUiState(
    val isLoading: Boolean = false,
    val wifiData: List<WifiHeatmapDto> = emptyList(),
    val mobileData: List<MobileHeatmapDto> = emptyList(),
    val directory: AuditoriumDirectoryState = AuditoriumDirectoryState.Loading(),
    val error: String? = null
)
