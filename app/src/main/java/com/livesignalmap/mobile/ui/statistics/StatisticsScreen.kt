package com.livesignalmap.mobile.ui.statistics

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.livesignalmap.mobile.R
import com.livesignalmap.mobile.domain.statistics.MetricStatistics
import com.livesignalmap.mobile.ui.components.*
import com.livesignalmap.mobile.ui.measurement.MeasurementViewModel
import com.livesignalmap.mobile.ui.model.NetworkMode
import com.livesignalmap.mobile.ui.screens.MeasurementHistoryRow
import com.livesignalmap.mobile.ui.screens.formatMeasurementValue
import com.livesignalmap.mobile.ui.theme.SignalSpacing
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

@Composable
internal fun StatisticsScreen(
    model: StatisticsViewModel,
    measurement: MeasurementViewModel,
    auditoriumLabels: Map<Long, String>,
    onMeasurement: () -> Unit,
    modifier: Modifier = Modifier
) {
    val state by model.state.collectAsStateWithLifecycle()
    val filter by model.filter.collectAsStateWithLifecycle()
    val retryFailed by measurement.retryScheduleFailed.collectAsStateWithLifecycle()
    var metric by rememberSaveable { mutableStateOf(StatisticsMetric.DOWNLOAD) }
    var expanded by rememberSaveable { mutableStateOf(false) }
    val locale = LocalConfiguration.current.locales[0]
    val zone = ZoneId.systemDefault()
    val formatter = remember(locale, zone) {
        DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT).withLocale(locale).withZone(zone)
    }
    val data = (state as? StatisticsState.Data)?.takeIf { it.filter == filter }

    Box(modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier.widthIn(max = SignalSpacing.ContentWidth).fillMaxSize().testTag("statistics_list"),
            contentPadding = PaddingValues(SignalSpacing.Large),
            verticalArrangement = Arrangement.spacedBy(SignalSpacing.Medium)
        ) {
            item(key = "heading") { ScreenHeading(stringResource(R.string.statistics_title)) }
            item(key = "filters") {
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    val largeText = LocalDensity.current.fontScale > 1.3f
                    val mobileWeight = if (maxWidth < 300.dp || largeText) 1.55f else 1f
                    if (maxWidth >= 520.dp && !largeText) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(SignalSpacing.Small)
                        ) {
                            NetworkModeSelector(filter.network, model::selectNetwork, modifier = Modifier.weight(3f))
                            MeasurementPeriodSelector(filter.period, model::selectPeriod, modifier = Modifier.weight(2f))
                        }
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(SignalSpacing.Small)) {
                            NetworkModeSelector(filter.network, model::selectNetwork, mobileWeight = mobileWeight)
                            MeasurementPeriodSelector(filter.period, model::selectPeriod)
                        }
                    }
                }
            }
            when {
                state == StatisticsState.Failed -> item(key = "error") {
                    SignalNotice(stringResource(R.string.measurement_history_unavailable), tone = SignalNoticeTone.ERROR,
                        actionLabel = stringResource(R.string.auditorium_directory_retry), onAction = model::retry)
                }
                data == null -> item(key = "loading") { SignalLoading(stringResource(R.string.statistics_loading)) }
                data.history.isEmpty() -> item(key = "empty") {
                    SignalCard {
                        Text(
                            stringResource(if (data.hasHistory) R.string.statistics_empty_filter else R.string.measurement_history_empty),
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(stringResource(if (data.hasHistory) R.string.statistics_empty_filter_hint else R.string.statistics_empty_hint))
                        Button(onClick = onMeasurement, modifier = Modifier.heightIn(min = SignalSpacing.TouchTarget)) {
                            Text(stringResource(R.string.statistics_open_measurement))
                        }
                    }
                }
                else -> {
                    val series = data.series.getValue(metric)
                    item(key = "summary") { StatisticsSummary(data, locale) }
                    item(key = "chart") {
                        SignalCard {
                            Text(stringResource(R.string.statistics_speed_trend), Modifier.semantics { heading() },
                                style = MaterialTheme.typography.titleMedium)
                            SpeedMetricSelector(metric) { metric = it }
                            StatisticsChart(series, locale, formatter)
                            if (series.summary != null) {
                                MetricDetails(series.summary, locale, expanded) { expanded = !expanded }
                            }
                        }
                    }
                    item(key = "history") {
                        Text(stringResource(R.string.statistics_history), Modifier.testTag("statistics_history").semantics { heading() },
                            style = MaterialTheme.typography.titleLarge)
                    }
                    if (retryFailed) item(key = "retry_error") {
                        SignalNotice(stringResource(R.string.measurement_retry_schedule_failed), tone = SignalNoticeTone.ERROR)
                    }
                    items(data.history, key = { "measurement:${it.id}" }) { row ->
                        MeasurementHistoryRow(row, locale, formatter, row.auditoriumId?.let(auditoriumLabels::get)) {
                            measurement.retryMeasurementSync(row)
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StatisticsSummary(data: StatisticsState.Data, locale: Locale) {
    val speedUnit = stringResource(R.string.measurement_mbps)
    val latency = data.series.getValue(StatisticsMetric.LATENCY).summary?.mean
    SignalCard {
        Text(stringResource(R.string.statistics_summary), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val columns = if (maxWidth >= 280.dp && LocalDensity.current.fontScale <= 1.3f) 2 else 1
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                maxItemsInEachRow = columns,
                horizontalArrangement = Arrangement.spacedBy(SignalSpacing.Medium),
                verticalArrangement = Arrangement.spacedBy(SignalSpacing.Small)
            ) {
                SummaryValue(stringResource(R.string.statistics_mean_download),
                    displayMetric(data.series.getValue(StatisticsMetric.DOWNLOAD).summary?.mean, locale, speedUnit),
                    Modifier.weight(1f))
                SummaryValue(stringResource(R.string.statistics_mean_upload),
                    displayMetric(data.series.getValue(StatisticsMetric.UPLOAD).summary?.mean, locale, speedUnit),
                    Modifier.weight(1f))
                SummaryValue(stringResource(R.string.statistics_count), data.history.size.toString(), Modifier.weight(1f))
                if (latency != null) {
                    SummaryValue(stringResource(R.string.statistics_mean_latency),
                        displayMetric(latency, locale, stringResource(R.string.measurement_ms)), Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun SummaryValue(label: String, value: String, modifier: Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(SignalSpacing.Tiny)) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
private fun SpeedMetricSelector(selected: StatisticsMetric, onSelect: (StatisticsMetric) -> Unit) {
    val options = listOf(StatisticsMetric.DOWNLOAD to R.string.measurement_download_label,
        StatisticsMetric.UPLOAD to R.string.measurement_upload_label)
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().height(IntrinsicSize.Min).testTag("statistics_metric_selector")) {
        options.forEachIndexed { index, (metric, label) ->
            SegmentedButton(
                selected = selected == metric, onClick = { onSelect(metric) },
                modifier = Modifier.weight(1f).fillMaxHeight().heightIn(min = SignalSpacing.TouchTarget),
                shape = SegmentedButtonDefaults.itemShape(index, options.size, baseShape = MaterialTheme.shapes.small),
                label = { Text(stringResource(label), style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center) }
            )
        }
    }
}

@Composable
private fun MetricDetails(summary: MetricStatistics, locale: Locale, expanded: Boolean, toggle: () -> Unit) {
    val unit = stringResource(R.string.measurement_mbps)
    HorizontalDivider()
    TextButton(onClick = toggle, modifier = Modifier.fillMaxWidth().heightIn(min = SignalSpacing.TouchTarget)) {
        Text(stringResource(if (expanded) R.string.statistics_collapse_details else R.string.statistics_details))
    }
    if (expanded) {
        StatisticsRow("Минимум", displayMetric(summary.min, locale, unit))
        StatisticsRow("Максимум", displayMetric(summary.max, locale, unit))
        StatisticsRow("Медиана", displayMetric(summary.median, locale, unit))
        if (summary.count == 1) Text("Одного измерения недостаточно, чтобы оценить разброс.")
        StatisticsRow("Учтено измерений", summary.count.toString())
        StatisticsRow("Дисперсия", displayMetric(summary.variance, locale, "($unit)²"))
        StatisticsRow("Стандартное отклонение", displayMetric(summary.deviation, locale, unit))
        StatisticsRow("Коэффициент вариации", displayMetric(summary.variationPercent, locale, "%"))
        StatisticsRow("P10", displayMetric(summary.p10, locale, unit))
        StatisticsRow("P90", displayMetric(summary.p90, locale, unit))
        Text(
            "Медиана — середина выборки. Дисперсия и стандартное отклонение описывают разброс. " +
                "Коэффициент вариации выражает его относительно среднего. P10 и P90 — значения на 10% и 90% отсортированной выборки.",
            style = MaterialTheme.typography.bodySmall
        )
    }
}

@Composable
private fun StatisticsRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(SignalSpacing.Small)) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Text(value, Modifier.weight(1f), style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.End)
    }
}

internal fun displayMetric(value: Double?, locale: Locale, unit: String): String =
    value?.let { "${formatMeasurementValue(it, locale)} $unit" } ?: "Нет данных"
