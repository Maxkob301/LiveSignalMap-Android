
package com.livesignalmap.mobile.data.repository

import com.livesignalmap.mobile.data.model.AuditoriumMapRegionDto
import com.livesignalmap.mobile.data.model.MobileHeatmapDto
import com.livesignalmap.mobile.data.model.WifiHeatmapDto
import com.livesignalmap.mobile.data.network.ApiService
import com.livesignalmap.mobile.data.network.RetrofitClient
import com.livesignalmap.mobile.domain.model.MeasurementInterval
import com.livesignalmap.mobile.domain.model.MobileHeatmapAggregate
import com.livesignalmap.mobile.domain.model.WifiHeatmapAggregate
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

class HeatmapRepository(private val api: ApiService = RetrofitClient.apiService) {

    suspend fun getWifiHeatmap(interval: MeasurementInterval): List<WifiHeatmapAggregate> {
        return api.getWifiHeatmap(
            from = interval.from.toQueryTime(),
            to = interval.to.toQueryTime()
        ).map { it.toAggregate() }
    }

    suspend fun getMobileHeatmap(interval: MeasurementInterval): List<MobileHeatmapAggregate> {
        return api.getMobileHeatmap(
            from = interval.from.toQueryTime(),
            to = interval.to.toQueryTime()
        ).map { it.toAggregate() }
    }

    suspend fun getAuditoriumMapRegions(): List<AuditoriumMapRegionDto> {
        return api.getAuditoriumMapRegions()
    }
}

// Контроллер принимает LocalDateTime и интерпретирует границы v2 как UTC.
private fun Instant.toQueryTime(): String =
    LocalDateTime.ofInstant(this, ZoneOffset.UTC).format(DateTimeFormatter.ISO_LOCAL_DATE_TIME)

internal fun WifiHeatmapDto.toAggregate() = WifiHeatmapAggregate(
    auditoriumId, auditoriumName, building, medianDownloadSpeed, medianUploadSpeed,
    medianLatencyMs, medianRssi, measurementCount, installationCount
)

internal fun MobileHeatmapDto.toAggregate() = MobileHeatmapAggregate(
    auditoriumId, auditoriumName, building, operator, medianDownloadSpeed, medianUploadSpeed,
    medianLatencyMs, measurementCount, installationCount
)
