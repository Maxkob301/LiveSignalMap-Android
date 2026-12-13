package com.livesignalmap.mobile.ui.mapper

import androidx.compose.ui.graphics.Color
import com.livesignalmap.mobile.data.model.AuditoriumMapRegionDto
import com.livesignalmap.mobile.domain.model.HeatmapAggregate
import com.livesignalmap.mobile.ui.theme.HeatmapColors

object HeatmapColorMapper {
    fun forAggregates(
        aggregates: List<HeatmapAggregate>,
        regions: List<AuditoriumMapRegionDto>
    ): Map<String, Color> {
        val byAuditorium = aggregates.associateBy { it.auditoriumId }
        return regions.mapNotNull { region ->
            val aggregate = byAuditorium[region.auditoriumId] ?: return@mapNotNull null
            val speed = aggregate.medianDownloadSpeed ?: return@mapNotNull null
            if (aggregate.measurementCount <= 0 || !speed.isFinite() || speed < 0.0) return@mapNotNull null
            val color = when {
                speed >= 50.0 -> HeatmapColors.Good
                speed >= 20.0 -> HeatmapColors.Medium
                else -> HeatmapColors.Poor
            }
            region.regionId to color
        }.toMap()
    }
}
