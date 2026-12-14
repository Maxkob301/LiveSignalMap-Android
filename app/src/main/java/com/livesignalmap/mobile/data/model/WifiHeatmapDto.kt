package com.livesignalmap.mobile.data.model

import com.google.gson.annotations.SerializedName

data class WifiHeatmapDto(
    @SerializedName("auditoriumId") val auditoriumId: Long,
    @SerializedName("auditoriumName") val auditoriumName: String,
    @SerializedName("building") val building: String,
    @SerializedName("medianDownloadSpeed") val medianDownloadSpeed: Double?,
    @SerializedName("medianUploadSpeed") val medianUploadSpeed: Double?,
    @SerializedName("medianLatencyMs") val medianLatencyMs: Double?,
    @SerializedName("medianRssi") val medianRssi: Double?,
    @SerializedName("measurementCount") val measurementCount: Long,
    @SerializedName("installationCount") val installationCount: Long
)