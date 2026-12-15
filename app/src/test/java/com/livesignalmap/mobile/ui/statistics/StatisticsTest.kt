package com.livesignalmap.mobile.ui.statistics

import androidx.lifecycle.viewModelScope
import com.livesignalmap.mobile.data.local.entity.MeasurementEntity
import com.livesignalmap.mobile.domain.model.MeasurementPeriod
import com.livesignalmap.mobile.domain.model.MeasurementSyncStatus
import com.livesignalmap.mobile.domain.statistics.MetricSample
import com.livesignalmap.mobile.domain.statistics.MetricPoint
import com.livesignalmap.mobile.domain.statistics.StatisticsCalculator
import com.livesignalmap.mobile.ui.model.NetworkMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

@OptIn(ExperimentalCoroutinesApi::class)
class StatisticsTest {
    @Test
    fun yAxisUsesReadableStepsAndCoversTheSeries() {
        assertEquals(listOf(0.0, 25.0, 50.0, 75.0, 100.0, 125.0), chartTicks(104.125))
        assertEquals(listOf(0.0, 2.0, 4.0, 6.0, 8.0, 10.0), chartTicks(9.0))
        for (maximum in listOf(0.0, 0.0001, 0.04, 0.6, 10_000.0)) {
            val ticks = chartTicks(maximum)
            assertTrue(ticks.size in 5..6)
            assertEquals(ticks.size, ticks.distinct().size)
            assertTrue(ticks.last() >= maximum)
            assertTrue(ticks[1] >= 0.01)
        }
    }

    @Test
    fun selectedPointRoundsTheLabelAndUsesLocalDateAndTime() {
        val point = MetricPoint("sample", Instant.parse("2026-12-05T03:07:00Z").toEpochMilli(), 84.125, null)
        fun label(locale: Locale) = selectedPointLabel(
            point, "Мбит/с", locale,
            DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT)
                .withLocale(locale).withZone(ZoneOffset.ofHours(3))
        )
        val russian = label(Locale.forLanguageTag("ru-RU"))
        assertTrue(russian.contains("84,13 Мбит/с"))
        assertTrue(russian.contains("05.12.2026"))
        assertTrue(russian.contains("06:07"))
        val english = label(Locale.US)
        assertTrue(english.contains("84.13 Мбит/с"))
        assertTrue(english.contains("12/5/26"))
        assertTrue(english.contains("6:07"))
        assertTrue(english.endsWith("AM"))
        assertEquals(84.125, point.value, 0.0)
    }
    @Test
    fun populationStatisticsAndInterpolatedPercentiles() {
        val summary = calculate(1.0, 3.0, 7.0, 9.0).summary!!
        assertEquals(4, summary.count)
        assertEquals(5.0, summary.mean, 1e-12)
        assertEquals(5.0, summary.median, 1e-12)
        assertEquals(1.0, summary.min, 0.0)
        assertEquals(9.0, summary.max, 0.0)
        assertEquals(10.0, summary.variance, 1e-12)
        assertEquals(kotlin.math.sqrt(10.0), summary.deviation, 1e-12)
        assertEquals(63.24555320336759, summary.variationPercent!!, 1e-12)
        assertEquals(1.6, summary.p10, 1e-12)
        assertEquals(8.4, summary.p90, 1e-12)
        assertEquals(7.0, calculate(9.0, 7.0, 1.0).summary!!.median, 0.0)
    }

    @Test
    fun missingAndInvalidValuesAreExcludedAndZeroIsKept() {
        assertNull(calculate(null, Double.NaN, Double.POSITIVE_INFINITY, -1.0, 10000.1).summary)
        assertNull(calculate(0.0, 0.0).summary!!.variationPercent)
        val one = calculate(4.0, null).summary!!
        assertEquals(listOf(4.0, 4.0, 4.0, 4.0, 4.0, 4.0),
            listOf(one.min, one.max, one.mean, one.median, one.p10, one.p90))
        assertEquals(0.0, one.variance, 0.0)
        assertEquals(0.0, one.deviation, 0.0)
        assertEquals(0.0, calculate(3.0, 3.0, 3.0).summary!!.variationPercent!!, 0.0)
    }

    @Test
    fun singleAndFlatZeroSeriesSelectOnlyActualMeasurements() {
        val single = calculate(null, 0.0, null)
        assertEquals(listOf("1"), single.display.map { it.id })
        assertEquals(0, nearestPoint(single.points, 99.0, 12.0))
        assertEquals(0.0, single.summary!!.mean, 0.0)
        assertEquals("0.00 Мбит/с", displayMetric(single.summary.mean, Locale.US, "Мбит/с"))
        assertEquals("Нет данных", displayMetric(calculate(null).summary?.mean, Locale.US, "Мбит/с"))

        val flat = calculate(0.0, null, 0.0)
        assertEquals(listOf("0", "2"), flat.display.map { it.id })
        assertEquals("0", flat.points[nearestPoint(flat.points, 0.9, 0.0)].id)
        assertEquals("2", flat.points[nearestPoint(flat.points, 1.1, 0.0)].id)
    }

    @Test
    fun movingAverageUsesFiveValidPointsInOrderAndTimestampTiesUseId() {
        val series = StatisticsCalculator.calculate(listOf(
            MetricSample("b", 1, 2.0), MetricSample("a", 1, 1.0),
            MetricSample("missing", 2, null), MetricSample("c", 30, 3.0),
            MetricSample("d", 32, 4.0), MetricSample("e", 900, 5.0),
            MetricSample("f", 901, 6.0)
        ))
        assertEquals(listOf("a", "b", "c", "d", "e", "f"), series.points.map { it.id })
        assertEquals(listOf(null, null, null, null, 3.0, 4.0), series.points.map { it.movingAverage })
        assertEquals(1, nearestPoint(series.points, 1.0, 2.0))
        assertEquals("d", series.points[nearestPoint(series.points, 100.0, 0.0)].id)
    }

    @Test
    fun renderingLimitDoesNotAffectStatsAndPreservesSpikes() {
        val series = StatisticsCalculator.calculate((0 until 5000).map {
            MetricSample(it.toString(), it.toLong(), if (it == 123) 200.0 else 0.0)
        })
        assertEquals(5000, series.summary!!.count)
        assertTrue(series.display.size <= 1200)
        assertTrue(series.display.any { it.value == 200.0 })
        assertEquals(series.points.first(), series.display.first())
        assertEquals(series.points.last(), series.display.last())
    }

    @Test
    fun filtersAndReactsUsingTheSameRowsForGraphAndHistory() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        val now = Instant.parse("2026-03-29T02:10:00Z")
        val cutoff = now.minusSeconds(30 * 86400).toEpochMilli()
        val rows = MutableStateFlow(listOf(
            row("outside", cutoff - 1), row("edge", cutoff),
            row("mobile", now.toEpochMilli(), "CELLULAR"),
            row("future", now.plusSeconds(1).toEpochMilli())
        ))
        val model = StatisticsViewModel(rows, Clock.fixed(now, ZoneOffset.ofHours(-5)), dispatcher)
        val collect = backgroundScope.launch { model.state.collect {} }
        try {
            runCurrent()
            var data = model.state.value as StatisticsState.Data
            assertEquals(listOf("edge"), data.history.map { it.id })
            assertNull(data.series.getValue(StatisticsMetric.LATENCY).summary)
            model.selectNetwork(NetworkMode.MOBILE)
            runCurrent()
            data = model.state.value as StatisticsState.Data
            assertEquals(listOf("mobile"), data.history.map { it.id })
            rows.value += row("new", now.toEpochMilli(), "MOBILE").copy(syncStatus = MeasurementSyncStatus.FAILED)
            runCurrent()
            data = model.state.value as StatisticsState.Data
            assertEquals(2, data.validMeasurements)
            assertEquals(data.history.map { it.id }, data.series.getValue(StatisticsMetric.DOWNLOAD).points.map { it.id })
            model.selectNetwork(NetworkMode.WIFI)
            model.selectPeriod(MeasurementPeriod.ALL_TIME)
            runCurrent()
            data = model.state.value as StatisticsState.Data
            assertEquals(listOf("edge", "outside"), data.history.map { it.id })
        } finally {
            collect.cancel()
            model.viewModelScope.cancel()
            runCurrent()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun localReadFailureIsDistinctFromEmptyHistoryAndCanBeRetried() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        var fail = true
        val model = StatisticsViewModel(flow {
            if (fail) throw IllegalStateException("Local read failed")
            emit(emptyList())
        }, background = dispatcher)
        val collect = backgroundScope.launch { model.state.collect {} }
        try {
            assertEquals(StatisticsState.Loading, model.state.value)
            runCurrent()
            assertEquals(StatisticsState.Failed, model.state.value)
            fail = false
            model.retry()
            runCurrent()
            val data = model.state.value as StatisticsState.Data
            assertFalse(data.hasHistory)
            assertTrue(data.history.isEmpty())
        } finally {
            collect.cancel()
            model.viewModelScope.cancel()
            runCurrent()
            Dispatchers.resetMain()
        }
    }

    private fun calculate(vararg values: Double?) = StatisticsCalculator.calculate(
        values.mapIndexed { i, value -> MetricSample(i.toString(), i.toLong(), value) }
    )

    private fun row(id: String, time: Long, network: String = "WIFI") = MeasurementEntity(
        id, network, 23.0, 4.0, null, null, null, null, null, time, MeasurementSyncStatus.LOCAL_ONLY
    )
}
