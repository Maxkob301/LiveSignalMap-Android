package com.livesignalmap.mobile.data.model

import com.google.gson.annotations.SerializedName

data class MobileHeatmapDto(
    @SerializedName("auditoriumId") val auditoriumId: Long,
    @SerializedName("auditoriumName") val auditoriumName: String,
    @SerializedName("building") val building: String,
    @SerializedName("operator") val operator: String?,
    @SerializedName("medianDownloadSpeed") val medianDownloadSpeed: Double?,
    @SerializedName("medianUploadSpeed") val medianUploadSpeed: Double?,
    @SerializedName("medianLatencyMs") val medianLatencyMs: Double?,
    @SerializedName("measurementCount") val measurementCount: Long,
    @SerializedName("installationCount") val installationCount: Long
)