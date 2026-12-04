
package com.livesignalmap.mobile.ui.mapper

import androidx.compose.ui.graphics.Color
import com.livesignalmap.mobile.data.model.AuditoriumMapRegionDto
import com.livesignalmap.mobile.data.model.MobileHeatmapDto
import com.livesignalmap.mobile.data.model.WifiHeatmapDto
import com.livesignalmap.mobile.ui.theme.HeatmapColors

object HeatmapColorMapper {

    private fun colorForSpeed(speed: Double): Color {
        return when {
            speed >= 50.0 -> HeatmapColors.Good
            speed >= 20.0 -> HeatmapColors.Medium
            else -> HeatmapColors.Poor
        }
    }

    fun forWifi(
        measurements: List<WifiHeatmapDto>,
        regions: List<AuditoriumMapRegionDto>
    ): Map<String, Color> {

        val speedsByAuditorium = measurements
            .filter {
                it.measurementCount > 0 &&
                        it.avgDownloadSpeed != null &&
                        it.avgDownloadSpeed.isFinite() &&
                        it.avgDownloadSpeed >= 0.0
            }
            .groupBy { it.auditoriumId }
            .mapValues { (_, values) ->
                values.sumOf {
                    it.avgDownloadSpeed!! * it.measurementCount
                } / values.sumOf {
                    it.measurementCount
                }
            }

        return regions.mapNotNull { region ->
            val speed = speedsByAuditorium[region.auditoriumId]
                ?: return@mapNotNull null

            region.regionId to colorForSpeed(speed)
        }.toMap()
    }

    fun forMobile(
        measurements: List<MobileHeatmapDto>,
        regions: List<AuditoriumMapRegionDto>
    ): Map<String, Color> {

        val speedsByAuditorium = measurements
            .filter {
                it.measurementCount > 0 &&
                        it.avgDownloadSpeed != null &&
                        it.avgDownloadSpeed.isFinite() &&
                        it.avgDownloadSpeed >= 0.0
            }
            .groupBy { it.auditoriumId }
            .mapValues { (_, values) ->
                values.sumOf {
                    it.avgDownloadSpeed!! * it.measurementCount
                } / values.sumOf {
                    it.measurementCount
                }
            }

        return regions.mapNotNull { region ->
            val speed = speedsByAuditorium[region.auditoriumId]
                ?: return@mapNotNull null

            region.regionId to colorForSpeed(speed)
        }.toMap()
    }
}
