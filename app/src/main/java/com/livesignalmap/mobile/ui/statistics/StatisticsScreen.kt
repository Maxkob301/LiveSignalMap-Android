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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.livesignalmap.mobile.R
import com.livesignalmap.mobile.domain.statistics.MetricStatistics
import com.livesignalmap.mobile.ui.components.*
import com.livesignalmap.mobile.ui.measurement.MeasurementViewModel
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
    var historyTab by rememberSaveable { mutableStateOf(false) }
    var metric by rememberSaveable { mutableStateOf(StatisticsMetric.DOWNLOAD) }
    var showMovingAverage by rememberSaveable { mutableStateOf(false) }
    var expanded by rememberSaveable { mutableStateOf(false) }
    val locale = LocalConfiguration.current.locales[0] ?: Locale.ROOT
    val zone = ZoneId.systemDefault()
    val formatter = remember(locale, zone) {
        DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT).withLocale(locale).withZone(zone)
    }
    val data = (state as? StatisticsState.Data)?.takeIf { it.filter == filter }

    Box(modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier.widthIn(max = SignalSpacing.ContentWidth).fillMaxSize().testTag("statistics_list"),
            contentPadding = PaddingValues(SignalSpacing.Large),
            verticalArrangement = Arrangement.spacedBy(SignalSpacing.Large)
        ) {
            item {
                ScreenHeading(stringResource(R.string.statistics_title), subtitle = "Ваши измерения и динамика качества связи")
            }
            item {
                val tabs = listOf("Обзор", "История")
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    tabs.forEachIndexed { index, label ->
                        SegmentedButton(
                            selected = historyTab == (index == 1),
                            onClick = { historyTab = index == 1 },
                            shape = SegmentedButtonDefaults.itemShape(index, tabs.size),
                            label = { Text(label) }
                        )
                    }
                }
            }
            item { NetworkModeSelector(filter.network, model::selectNetwork) }
            item { MeasurementPeriodSelector(filter.period, model::selectPeriod) }

            when {
                state == StatisticsState.Failed -> item {
                    SignalNotice(stringResource(R.string.measurement_history_unavailable), tone = SignalNoticeTone.ERROR,
                        actionLabel = "Повторить", onAction = model::retry)
                }
                data == null -> item { SignalLoading("Загрузка измерений…") }
                !data.hasHistory || data.history.isEmpty() || (!historyTab && data.validMeasurements == 0) -> item {
                    SignalCard {
                        Text(
                            when {
                                !data.hasHistory -> stringResource(R.string.measurement_history_empty)
                                data.history.isEmpty() -> "Нет измерений по выбранным фильтрам"
                                else -> "Нет валидных значений в выбранных измерениях"
                            },
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(if (data.hasHistory && data.history.isEmpty()) "Измените тип сети или период либо выполните новый замер."
                            else "Выполните измерение, чтобы увидеть статистику.")
                        Button(onClick = onMeasurement, modifier = Modifier.heightIn(min = SignalSpacing.TouchTarget)) {
                            Text("Перейти к измерению")
                        }
                    }
                }
                historyTab -> {
                    if (retryFailed) item { SignalNotice(stringResource(R.string.measurement_retry_schedule_failed), tone = SignalNoticeTone.ERROR) }
                    items(data.history, key = { it.id }) { row ->
                        MeasurementHistoryRow(row, locale, formatter, row.auditoriumId?.let(auditoriumLabels::get)) {
                            measurement.retryMeasurementSync(row)
                        }
                    }
                }
                else -> {
                    val series = data.series.getValue(metric)
                    item {
                        SignalCard {
                            Text("Средняя загрузка", style = MaterialTheme.typography.labelLarge)
                            Text(
                                displayMetric(data.series.getValue(StatisticsMetric.DOWNLOAD).summary?.mean, locale, "Мбит/с"),
                                style = MaterialTheme.typography.headlineLarge,
                                color = MaterialTheme.colorScheme.primary
                            )
                            StatisticsRow("Средняя отдача",
                                displayMetric(data.series.getValue(StatisticsMetric.UPLOAD).summary?.mean, locale, "Мбит/с"))
                            StatisticsRow("Средняя задержка",
                                displayMetric(data.series.getValue(StatisticsMetric.LATENCY).summary?.mean, locale, "мс"))
                            HorizontalDivider()
                            StatisticsRow("Измерений за период", data.validMeasurements.toString())
                        }
                    }
                    item {
                        SignalCard {
                            Text("Динамика измерений", style = MaterialTheme.typography.titleLarge)
                            MetricSelector(metric) { metric = it }
                            StatisticsChart(series, metric.unit, locale, formatter, showMovingAverage)
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(SignalSpacing.Small)) {
                                Text("Скользящее среднее", Modifier.weight(1f))
                                Switch(
                                    checked = showMovingAverage, onCheckedChange = { showMovingAverage = it },
                                    modifier = Modifier.testTag("moving_average_switch").semantics {
                                        contentDescription = "Скользящее среднее за 5 замеров"
                                    }
                                )
                            }
                        }
                    }
                    item { SummaryCard(series.summary, locale, metric.unit, expanded) { expanded = !expanded } }
                }
            }
        }
    }
}

private val StatisticsMetric.unit: String
    get() = if (this == StatisticsMetric.LATENCY) "мс" else "Мбит/с"

@Composable
private fun MetricSelector(selected: StatisticsMetric, onSelect: (StatisticsMetric) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    val labels = mapOf(StatisticsMetric.DOWNLOAD to "Загрузка", StatisticsMetric.UPLOAD to "Отдача", StatisticsMetric.LATENCY to "Задержка")
    Box {
        OutlinedButton(onClick = { expanded = true }, modifier = Modifier.heightIn(min = SignalSpacing.TouchTarget)) {
            Text("Показатель: ${labels.getValue(selected)} ▾")
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            labels.forEach { (metric, label) ->
                DropdownMenuItem(text = { Text(label) }, onClick = { expanded = false; onSelect(metric) })
            }
        }
    }
}

@Composable
private fun SummaryCard(
    summary: MetricStatistics?, locale: Locale, unit: String, expanded: Boolean, toggle: () -> Unit
) {
    SignalCard {
        Text("Статистические показатели", style = MaterialTheme.typography.titleLarge)
        StatisticsRow("Минимум", displayMetric(summary?.min, locale, unit))
        StatisticsRow("Максимум", displayMetric(summary?.max, locale, unit))
        StatisticsRow("Медиана", displayMetric(summary?.median, locale, unit))
        if (summary?.count == 1) Text("Одного измерения недостаточно, чтобы оценить разброс.")
        HorizontalDivider()
        TextButton(onClick = toggle, modifier = Modifier.fillMaxWidth().heightIn(min = SignalSpacing.TouchTarget)) {
            Text(if (expanded) "Свернуть расширенную статистику" else "Расширенная статистика")
        }
        if (expanded) {
            StatisticsRow("Учтено измерений", (summary?.count ?: 0).toString())
            StatisticsRow("Дисперсия", displayMetric(summary?.variance, locale, "($unit)²"))
            StatisticsRow("Стандартное отклонение", displayMetric(summary?.deviation, locale, unit))
            StatisticsRow("Коэффициент вариации", displayMetric(summary?.variationPercent, locale, "%"))
            StatisticsRow("P10", displayMetric(summary?.p10, locale, unit))
            StatisticsRow("P90", displayMetric(summary?.p90, locale, unit))
            Text(
                "Медиана — середина выборки. Дисперсия и стандартное отклонение описывают разброс. " +
                    "Коэффициент вариации выражает его относительно среднего. P10 и P90 — значения на 10% и 90% отсортированной выборки.",
                style = MaterialTheme.typography.bodySmall
            )
        }
    }
}

@Composable
private fun StatisticsRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(SignalSpacing.Small)) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Text(value, style = MaterialTheme.typography.labelLarge)
    }
}

internal fun displayMetric(value: Double?, locale: Locale, unit: String): String =
    value?.let { "${formatMeasurementValue(it, locale)} $unit" } ?: "Нет данных"
