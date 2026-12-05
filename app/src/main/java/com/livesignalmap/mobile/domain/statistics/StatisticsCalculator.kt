package com.livesignalmap.mobile.domain.statistics

import kotlin.math.floor
import kotlin.math.sqrt

internal data class MetricSample(val id: String, val time: Long, val value: Double?)
internal data class MetricPoint(val id: String, val time: Long, val value: Double, val movingAverage: Double?)
internal data class MetricStatistics(
    val count: Int,
    val mean: Double,
    val median: Double,
    val min: Double,
    val max: Double,
    val variance: Double,
    val deviation: Double,
    val variationPercent: Double?,
    val p10: Double,
    val p90: Double
)

internal data class MetricSeries(val points: List<MetricPoint>, val summary: MetricStatistics?) {
    val display = displayPoints { it.value }
    val movingDisplay = displayPoints { it.movingAverage }

    // Для отрисовки сохраняем крайние точки и экстремумы последовательных групп.
    private fun displayPoints(valueOf: (MetricPoint) -> Double?): List<MetricPoint> {
        val available = points.filter { valueOf(it) != null }
        if (available.size <= 1200) return available
        val groupSize = (available.size - 1) / 599 + 1
        return buildList {
            add(available.first())
            for (start in available.indices step groupSize) {
                val end = start + minOf(groupSize, available.size - start)
                var low = start
                var high = start
                for (i in start + 1 until end) {
                    if (valueOf(available[i])!! < valueOf(available[low])!!) low = i
                    if (valueOf(available[i])!! > valueOf(available[high])!!) high = i
                }
                add(available[minOf(low, high)])
                if (low != high) add(available[maxOf(low, high)])
            }
            add(available.last())
        }.distinctBy { it.id }
    }
}

internal object StatisticsCalculator {
    fun isValid(value: Double?): Boolean = value != null && value in 0.0..10_000.0

    fun calculate(samples: List<MetricSample>): MetricSeries {
        val valid = samples.filter { isValid(it.value) }.sortedWith(compareBy(MetricSample::time, MetricSample::id))
        if (valid.isEmpty()) return MetricSeries(emptyList(), null)
        val sorted = valid.map { it.value!! }.sorted()
        val mean = sorted.average()
        val variance = sorted.sumOf { (it - mean) * (it - mean) } / sorted.size
        val deviation = sqrt(variance)
        val points = valid.mapIndexed { index, sample ->
            // Окно состоит из пяти валидных замеров вне зависимости от интервалов между ними.
            val moving = if (index >= 4) (index - 4..index).sumOf { valid[it].value!! } / 5 else null
            MetricPoint(sample.id, sample.time, sample.value!!, moving)
        }
        return MetricSeries(
            points,
            MetricStatistics(
                count = sorted.size, mean = mean, median = percentile(sorted, 0.5),
                min = sorted.first(), max = sorted.last(), variance = variance, deviation = deviation,
                variationPercent = if (mean == 0.0) null else (deviation / mean * 100).takeIf(Double::isFinite),
                p10 = percentile(sorted, 0.1), p90 = percentile(sorted, 0.9)
            )
        )
    }

    private fun percentile(sorted: List<Double>, quantile: Double): Double {
        val position = (sorted.size - 1) * quantile
        val lower = floor(position).toInt()
        return sorted[lower] + (sorted[minOf(lower + 1, sorted.lastIndex)] - sorted[lower]) * (position - lower)
    }
}
