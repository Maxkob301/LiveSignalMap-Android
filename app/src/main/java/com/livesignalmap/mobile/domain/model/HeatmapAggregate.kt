package com.livesignalmap.mobile.domain.model

sealed interface HeatmapAggregate {
    val auditoriumId: Long
    val medianDownloadSpeed: Double?
    val measurementCount: Long
}

data class WifiHeatmapAggregate(
    override val auditoriumId: Long,
    val auditoriumName: String,
    val building: String,
    override val medianDownloadSpeed: Double?,
    val medianUploadSpeed: Double?,
    val medianLatencyMs: Double?,
    val medianRssi: Double?,
    override val measurementCount: Long,
    val installationCount: Long
) : HeatmapAggregate

data class MobileHeatmapAggregate(
    override val auditoriumId: Long,
    val auditoriumName: String,
    val building: String,
    val operator: String?,
    override val medianDownloadSpeed: Double?,
    val medianUploadSpeed: Double?,
    val medianLatencyMs: Double?,
    override val measurementCount: Long,
    val installationCount: Long
) : HeatmapAggregate
