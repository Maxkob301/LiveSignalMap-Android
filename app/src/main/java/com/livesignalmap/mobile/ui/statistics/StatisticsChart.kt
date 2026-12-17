package com.livesignalmap.mobile.ui.statistics

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import com.livesignalmap.mobile.ui.theme.LocalSignalColors
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import com.livesignalmap.mobile.R
import com.livesignalmap.mobile.domain.statistics.MetricPoint
import com.livesignalmap.mobile.domain.statistics.MetricSeries
import com.livesignalmap.mobile.ui.screens.formatMeasurementValue
import com.livesignalmap.mobile.ui.theme.SignalSpacing
import java.text.NumberFormat
import java.time.Instant
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow

@Composable
internal fun StatisticsChart(
    series: MetricSeries,
    locale: Locale,
    date: DateTimeFormatter
) {
    val summary = series.summary
    if (summary == null) {
        Text(stringResource(R.string.statistics_chart_empty))
        return
    }

    val unit = stringResource(R.string.measurement_mbps)
    val points = series.points
    val firstTime = points.first().time
    val lastTime = points.last().time
    val timeSpan = lastTime.toDouble() - firstTime
    val ticks = remember(summary.max) { chartTicks(summary.max) }
    val max = ticks.last()
    var selected by remember(series) { mutableIntStateOf(if (points.size == 1) 0 else -1) }
    val chartColors = LocalSignalColors.current.chart
    val rawColor = chartColors.measurements
    val meanColor = chartColors.mean
    val grid = chartColors.grid
    val background = MaterialTheme.colorScheme.surface
    val labelStyle = MaterialTheme.typography.labelMedium.copy(color = MaterialTheme.colorScheme.onSurface)
    val measurer = rememberTextMeasurer()
    val labels = remember(ticks, locale, labelStyle, measurer) {
        val numbers = NumberFormat.getNumberInstance(locale).apply {
            maximumFractionDigits = 2
            isGroupingUsed = false
        }
        ticks.map { measurer.measure(numbers.format(it), labelStyle, softWrap = false, maxLines = 1) }
    }
    val density = LocalDensity.current
    val right = with(density) { 8.dp.toPx() }
    val left = labels.maxOf { it.size.width } + right
    val inset = labels.maxOf { it.size.height } / 2f + with(density) { 2.dp.toPx() }

    val chartDescription = stringResource(if (points.size == 1) R.string.statistics_chart_single_description
        else R.string.statistics_chart_description)
    Text(stringResource(R.string.statistics_chart_speed_axis, unit), style = MaterialTheme.typography.labelMedium)
    Canvas(
        Modifier.fillMaxWidth().height(176.dp).testTag("statistics_chart")
            .semantics { contentDescription = chartDescription }
            .pointerInput(series, left, right, inset, max) {
                detectTapGestures { tap ->
                    val width = (size.width - left - right).coerceAtLeast(1f)
                    val target = firstTime + ((tap.x - left) / width).coerceIn(0f, 1f) * timeSpan
                    val height = (size.height - 2 * inset).coerceAtLeast(1f)
                    val value = max * (1 - ((tap.y - inset) / height).coerceIn(0f, 1f))
                    selected = nearestPoint(points, target, value)
                }
            }
    ) {
        val width = (size.width - left - right).coerceAtLeast(1f)
        val height = (size.height - inset * 2).coerceAtLeast(1f)
        fun x(time: Long) = left + width * if (timeSpan == 0.0) 0.5f else ((time.toDouble() - firstTime) / timeSpan).toFloat()
        fun y(value: Double) = inset + height * (1 - value / max).toFloat()
        ticks.forEachIndexed { index, tick ->
            val label = labels[index]
            val position = y(tick)
            drawText(label, topLeft = Offset(left - right - label.size.width, position - label.size.height / 2f))
            drawLine(grid, Offset(left, position), Offset(left + width, position), 1.dp.toPx())
        }
        val visible = series.display
        var previous: Offset? = null
        for (point in visible) {
            val position = Offset(x(point.time), y(point.value))
            previous?.let { drawLine(rawColor, it, position, 2.5.dp.toPx()) }
            previous = position
        }
        drawMeanLine(meanColor, Offset(left, y(summary.mean)), Offset(left + width, y(summary.mean)))
        if (visible.size <= 80) {
            for (point in visible) {
                drawCircle(rawColor, 3.dp.toPx(), Offset(x(point.time), y(point.value)))
            }
        }
        points.getOrNull(selected)?.let { point ->
            val position = Offset(x(point.time), y(point.value))
            drawLine(grid, Offset(position.x, inset), Offset(position.x, inset + height), 1.dp.toPx())
            drawCircle(rawColor, 6.dp.toPx(), position)
            drawCircle(background, 3.dp.toPx(), position)
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(SignalSpacing.Tiny)) {
        val firstLabel = date.format(Instant.ofEpochMilli(firstTime))
        val lastLabel = date.format(Instant.ofEpochMilli(lastTime))
        if (firstLabel == lastLabel) {
            Text(firstLabel, Modifier.fillMaxWidth(), textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                style = MaterialTheme.typography.labelMedium)
        } else {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(SignalSpacing.Small)) {
                Text(firstLabel, Modifier.weight(1f), style = MaterialTheme.typography.labelMedium)
                Text(lastLabel, Modifier.weight(1f), textAlign = androidx.compose.ui.text.style.TextAlign.End,
                    style = MaterialTheme.typography.labelMedium)
            }
        }
        Text(stringResource(R.string.statistics_chart_time_axis), Modifier.fillMaxWidth(),
            style = MaterialTheme.typography.labelMedium, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    }
    Column(verticalArrangement = Arrangement.spacedBy(SignalSpacing.Tiny)) {
        ChartLegendItem(stringResource(R.string.statistics_chart_points), rawColor)
        ChartLegendItem(stringResource(R.string.statistics_chart_mean, displayMetric(summary.mean, locale, unit)), meanColor, dashed = true)
    }

    val point = points.getOrNull(selected)
    Text(
        if (point == null) stringResource(R.string.statistics_chart_select_point)
        else selectedPointLabel(point, unit, locale, date),
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }.testTag("selected_chart_point"),
        style = MaterialTheme.typography.bodyMedium
    )
    if (points.size > 1) {
        Row(horizontalArrangement = Arrangement.spacedBy(SignalSpacing.Small)) {
            TextButton(onClick = { selected-- }, enabled = selected > 0,
                modifier = Modifier.weight(1f).heightIn(min = SignalSpacing.TouchTarget)) {
                Text(stringResource(R.string.statistics_chart_previous))
            }
            TextButton(onClick = { selected++ }, enabled = selected < points.lastIndex,
                modifier = Modifier.weight(1f).heightIn(min = SignalSpacing.TouchTarget)) {
                Text(stringResource(R.string.statistics_chart_next))
            }
        }
    }
}

@Composable
private fun ChartLegendItem(label: String, color: Color, dashed: Boolean = false) {
    Row(horizontalArrangement = Arrangement.spacedBy(SignalSpacing.Small), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        Canvas(Modifier.size(width = 28.dp, height = 12.dp)) {
            if (dashed) drawMeanLine(color, Offset(0f, center.y), Offset(size.width, center.y))
            else drawCircle(color, radius = 4.dp.toPx())
        }
        Text(label, style = MaterialTheme.typography.bodySmall)
    }
}

private fun DrawScope.drawMeanLine(color: Color, start: Offset, end: Offset) {
    drawLine(color, start, end, strokeWidth = 1.5.dp.toPx(),
        pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx())))
}

internal fun selectedPointLabel(point: MetricPoint, unit: String, locale: Locale, date: DateTimeFormatter): String =
    "Выбранная точка: ${formatMeasurementValue(point.value, locale)} $unit · ${date.format(Instant.ofEpochMilli(point.time))}"

internal fun chartTicks(maximum: Double): List<Double> {
    // Нижний предел шага относится только к видимой шкале с двумя знаками.
    val target = if (maximum == 0.0) 0.25 else (maximum / 5).coerceAtLeast(0.01)
    val scale = 10.0.pow(floor(log10(target)))
    val multiplier = listOf(1.0, 2.0, 2.5, 5.0, 10.0).first { it * scale >= target }
    val step = multiplier * scale
    val divisions = maxOf(4, ceil(maximum / step).toInt())
    return (0..divisions).map { it * step }
}

internal fun nearestPoint(points: List<MetricPoint>, time: Double, value: Double): Int {
    val hit = points.binarySearch { it.time.toDouble().compareTo(time) }
    val index = if (hit >= 0) hit else {
        val upper = -hit - 1
        when {
            upper == 0 -> 0
            upper == points.size -> points.lastIndex
            time - points[upper - 1].time <= points[upper].time - time -> upper - 1
            else -> upper
        }
    }
    val groupTime = points[index].time
    var first = index
    while (first > 0 && points[first - 1].time == groupTime) first--
    var best = first
    var candidate = first + 1
    while (candidate < points.size && points[candidate].time == groupTime) {
        if (abs(points[candidate].value - value) < abs(points[best].value - value)) best = candidate
        candidate++
    }
    return best
}
