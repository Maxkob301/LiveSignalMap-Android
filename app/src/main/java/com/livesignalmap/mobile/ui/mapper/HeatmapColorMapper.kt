package com.livesignalmap.mobile.ui.mapper

import com.livesignalmap.mobile.domain.model.HeatmapAggregate

internal enum class NetworkQuality(val activeBars: Int) {
    NO_DATA(0), LOW(1), MEDIUM(2), HIGH(3)
}

internal object HeatmapColorMapper {
    fun classify(aggregate: HeatmapAggregate?): NetworkQuality {
        val speed = aggregate?.medianDownloadSpeed ?: return NetworkQuality.NO_DATA
        if (aggregate.measurementCount <= 0 || !speed.isFinite() || speed < 0.0) return NetworkQuality.NO_DATA
        return when {
            speed >= 50.0 -> NetworkQuality.HIGH
            speed >= 20.0 -> NetworkQuality.MEDIUM
            else -> NetworkQuality.LOW
        }
    }
}
