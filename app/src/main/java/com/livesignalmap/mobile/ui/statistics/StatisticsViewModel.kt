package com.livesignalmap.mobile.ui.statistics

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.livesignalmap.mobile.data.local.entity.MeasurementEntity
import com.livesignalmap.mobile.domain.model.MeasurementPeriod
import com.livesignalmap.mobile.domain.statistics.MetricSample
import com.livesignalmap.mobile.domain.statistics.MetricSeries
import com.livesignalmap.mobile.domain.statistics.StatisticsCalculator
import com.livesignalmap.mobile.ui.model.NetworkMode
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.withContext
import java.time.Clock

internal enum class StatisticsMetric { DOWNLOAD, UPLOAD, LATENCY }

internal data class StatisticsFilter(
    val network: NetworkMode = NetworkMode.WIFI,
    val period: MeasurementPeriod = MeasurementPeriod.LAST_30_DAYS
)

internal sealed interface StatisticsState {
    data object Loading : StatisticsState
    data object Failed : StatisticsState
    data class Data(
        val filter: StatisticsFilter,
        val hasHistory: Boolean,
        val history: List<MeasurementEntity>,
        val validMeasurements: Int,
        val series: Map<StatisticsMetric, MetricSeries>
    ) : StatisticsState
}

@OptIn(ExperimentalCoroutinesApi::class)
internal class StatisticsViewModel(
    history: Flow<List<MeasurementEntity>>,
    private val clock: Clock = Clock.systemUTC(),
    private val background: CoroutineDispatcher = Dispatchers.Default
) : ViewModel() {
    private val _filter = MutableStateFlow(StatisticsFilter())
    val filter = _filter.asStateFlow()
    private val reload = MutableStateFlow(0)

    val state = reload.flatMapLatest {
        combine(history, filter) { rows, selected -> rows to selected }
            .mapLatest { (rows, selected) ->
                withContext(background) { calculate(rows, selected) }
            }
            .onStart<StatisticsState> { emit(StatisticsState.Loading) }
            .catch { emit(StatisticsState.Failed) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), StatisticsState.Loading)

    fun selectNetwork(network: NetworkMode) = _filter.update { it.copy(network = network) }
    fun selectPeriod(period: MeasurementPeriod) = _filter.update { it.copy(period = period) }
    fun retry() = reload.update { it + 1 }

    private fun calculate(rows: List<MeasurementEntity>, selected: StatisticsFilter): StatisticsState.Data {
        val now = clock.instant()
        val from = selected.period.startAt(now)?.toEpochMilli()
        val to = now.toEpochMilli()
        val filtered = rows.filter { row ->
            val sameNetwork = when (selected.network) {
                NetworkMode.WIFI -> row.networkType == "WIFI"
                NetworkMode.MOBILE -> row.networkType == "MOBILE" || row.networkType == "CELLULAR"
            }
            sameNetwork && row.createdAt <= to && (from == null || row.createdAt >= from)
        }.sortedWith(compareByDescending<MeasurementEntity> { it.createdAt }.thenBy { it.id })

        val series = StatisticsMetric.entries.associateWith { metric ->
            val samples = filtered.map { row ->
                val value = when (metric) {
                    StatisticsMetric.DOWNLOAD -> row.downloadSpeed
                    StatisticsMetric.UPLOAD -> row.uploadSpeed
                    StatisticsMetric.LATENCY -> row.latencyMs
                }
                MetricSample(row.id, row.createdAt, value)
            }
            StatisticsCalculator.calculate(samples)
        }
        val count = filtered.count {
            StatisticsCalculator.isValid(it.downloadSpeed) ||
                StatisticsCalculator.isValid(it.uploadSpeed) || StatisticsCalculator.isValid(it.latencyMs)
        }
        return StatisticsState.Data(selected, rows.isNotEmpty(), filtered, count, series)
    }
}
