package com.livesignalmap.mobile.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.livesignalmap.mobile.R
import com.livesignalmap.mobile.data.model.FloorRegion
import com.livesignalmap.mobile.domain.model.HeatmapAggregate
import com.livesignalmap.mobile.domain.model.MeasurementPeriod
import com.livesignalmap.mobile.domain.model.MobileHeatmapAggregate
import com.livesignalmap.mobile.domain.model.WifiHeatmapAggregate
import com.livesignalmap.mobile.ui.components.NetworkModeSelector
import com.livesignalmap.mobile.ui.components.QualityIndicatorStyle
import com.livesignalmap.mobile.ui.components.drawQualityIndicator
import com.livesignalmap.mobile.ui.components.label
import com.livesignalmap.mobile.ui.mapper.HeatmapColorMapper
import com.livesignalmap.mobile.ui.mapper.NetworkQuality
import com.livesignalmap.mobile.ui.model.NetworkMode
import com.livesignalmap.mobile.ui.theme.LocalSignalColors
import com.livesignalmap.mobile.ui.theme.SignalSpacing

@Composable
internal fun AuditoriumInfoPanel(
    region: FloorRegion,
    location: String,
    networkMode: NetworkMode,
    onNetworkMode: (NetworkMode) -> Unit,
    period: MeasurementPeriod,
    operator: String?,
    data: HeatmapAggregate?,
    layer: HeatmapLayerState<*>,
    directoryNotice: AuditoriumDirectoryNotice?,
    onClose: () -> Unit,
    onMeasure: (() -> Unit)?,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    val outsideMonitoring = directoryNotice == AuditoriumDirectoryNotice.MISSING
    Surface(
        modifier = modifier.testTag("auditorium_card"),
        shape = MaterialTheme.shapes.large,
        color = colors.surface,
        border = BorderStroke(1.dp, colors.outlineVariant),
        shadowElevation = SignalSpacing.Tiny
    ) {
        Column(Modifier.padding(SignalSpacing.Small)) {
            key(region.id) {
                val scroll = rememberScrollState()
                Column(
                    Modifier.weight(1f, fill = false)
                        .drawWithContent {
                            drawContent()
                            val scrollRange = scroll.maxValue
                            if (scrollRange == 0 || scrollRange == Int.MAX_VALUE || size.height == 0f) {
                                return@drawWithContent
                            }
                            val fade = SignalSpacing.Medium.toPx().coerceAtMost(size.height / 2f)
                            if (scroll.canScrollForward) {
                                val fadeStart = size.height - fade
                                drawRect(
                                    Brush.verticalGradient(listOf(Color.Transparent, colors.surface), fadeStart, size.height),
                                    topLeft = Offset(0f, fadeStart), size = Size(size.width, fade)
                                )
                            }
                            val thumbHeight = (size.height * size.height / (size.height + scrollRange))
                                .coerceIn(fade, size.height)
                            val thumbTop = (size.height - thumbHeight) * (scroll.value.toFloat() / scrollRange)
                            val inset = SignalSpacing.Tiny.toPx()
                            val x = if (layoutDirection == LayoutDirection.Ltr) size.width - inset else inset
                            drawLine(
                                colors.onSurfaceVariant, Offset(x, thumbTop), Offset(x, thumbTop + thumbHeight),
                                strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round
                            )
                        }
                        .testTag("auditorium_card_scroll")
                        .verticalScroll(scroll)
                        .padding(horizontal = SignalSpacing.Small),
                    verticalArrangement = Arrangement.spacedBy(SignalSpacing.Small)
                ) cardContent@{
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                region.number?.let { stringResource(R.string.map_room, it) }
                                    ?: stringResource(R.string.measurement_unnamed_room),
                                modifier = Modifier.semantics { heading() },
                                style = MaterialTheme.typography.titleLarge
                            )
                            Text(location, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                        }
                        IconButton(
                            onClick = onClose,
                            modifier = Modifier.size(SignalSpacing.TouchTarget).testTag("auditorium_card_close")
                        ) {
                            Icon(Icons.Default.Close, contentDescription = stringResource(R.string.map_close_room))
                        }
                    }
                    if (outsideMonitoring) {
                        Text(
                            stringResource(R.string.map_outside_monitoring),
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.onSurfaceVariant
                        )
                        return@cardContent
                    }
                    BoxWithConstraints(Modifier.fillMaxWidth()) {
                        NetworkModeSelector(
                            networkMode, onNetworkMode, Modifier.testTag("card_network_selector"),
                            mobileWeight = if (maxWidth < 300.dp || LocalDensity.current.fontScale > 1.3f) 1.7f else 1f
                        )
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(SignalSpacing.Tiny)) {
                        Text(stringResource(period.label()), style = MaterialTheme.typography.labelMedium)
                        if (networkMode == NetworkMode.MOBILE) {
                            Text(operator ?: stringResource(R.string.map_all_operators), style = MaterialTheme.typography.labelMedium)
                        }
                    }
                    if (directoryNotice != null) {
                        val message = when (directoryNotice) {
                            AuditoriumDirectoryNotice.LOADING -> R.string.auditorium_directory_loading
                            AuditoriumDirectoryNotice.FAILED -> R.string.auditorium_directory_failed
                            AuditoriumDirectoryNotice.MISSING -> R.string.map_outside_monitoring
                        }
                        Text(
                            stringResource(message), style = MaterialTheme.typography.bodyMedium,
                            color = if (directoryNotice == AuditoriumDirectoryNotice.FAILED) colors.error else colors.onSurfaceVariant
                        )
                    } else {
                        val status = when (layer) {
                            is HeatmapLayerState.Loading -> if (layer.data == null) R.string.map_loading else R.string.map_updating
                            is HeatmapLayerState.Failed -> if (layer.data == null) R.string.map_load_failed else R.string.map_update_failed
                            is HeatmapLayerState.Loaded -> null
                        }
                        if (status != null) {
                            Text(
                                stringResource(status), style = MaterialTheme.typography.bodySmall,
                                color = if (layer is HeatmapLayerState.Failed) colors.error else colors.onSurfaceVariant
                            )
                        }
                        if (data != null && data.measurementCount > 0) {
                            AuditoriumMetrics(data)
                        } else if (status == null || layer.data != null) {
                            Text(stringResource(R.string.map_no_measurements), style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
            onMeasure.takeUnless { outsideMonitoring }?.let {
                Button(
                    onClick = it,
                    contentPadding = PaddingValues(horizontal = SignalSpacing.Medium, vertical = SignalSpacing.Small),
                    modifier = Modifier.fillMaxWidth().padding(top = SignalSpacing.Small)
                        .heightIn(min = SignalSpacing.TouchTarget)
                ) {
                    Text(stringResource(R.string.map_card_measure))
                }
            }
        }
    }
}

@Composable
@OptIn(ExperimentalLayoutApi::class)
private fun AuditoriumMetrics(data: HeatmapAggregate) {
    val locale = LocalConfiguration.current.locales[0]
    val noData = stringResource(R.string.measurement_no_data)
    val quality = HeatmapColorMapper.classify(data)
    val speed = if (quality == NetworkQuality.NO_DATA) noData else {
        stringResource(R.string.map_speed_value, formatMeasurementValue(checkNotNull(data.medianDownloadSpeed), locale))
    }
    val upload = when (data) {
        is WifiHeatmapAggregate -> data.medianUploadSpeed
        is MobileHeatmapAggregate -> data.medianUploadSpeed
    }
    val latency = when (data) {
        is WifiHeatmapAggregate -> data.medianLatencyMs
        is MobileHeatmapAggregate -> data.medianLatencyMs
    }
    val installations = when (data) {
        is WifiHeatmapAggregate -> data.installationCount
        is MobileHeatmapAggregate -> data.installationCount
    }
    Column(verticalArrangement = Arrangement.spacedBy(SignalSpacing.Tiny)) {
        Text(stringResource(R.string.map_card_medians), style = MaterialTheme.typography.bodySmall)
        Text(stringResource(R.string.map_card_download), style = MaterialTheme.typography.labelLarge)
        Text(speed, Modifier.testTag("card_download_value"), style = MaterialTheme.typography.headlineMedium)
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(SignalSpacing.Small)) {
        val palette = LocalSignalColors.current.heatmap
        val style = QualityIndicatorStyle.DETAIL
        Canvas(Modifier.size(style.dimensions(quality))) { drawQualityIndicator(quality, palette, style) }
        Text(
            stringResource(when (quality) {
                NetworkQuality.HIGH -> R.string.map_card_quality_high
                NetworkQuality.MEDIUM -> R.string.map_card_quality_medium
                NetworkQuality.LOW -> R.string.map_card_quality_low
                NetworkQuality.NO_DATA -> R.string.map_legend_no_data
            }),
            style = MaterialTheme.typography.bodySmall
        )
    }
    val uploadText = upload?.takeIf { it.isFinite() && it >= 0.0 }?.let {
        stringResource(R.string.map_speed_value, formatMeasurementValue(it, locale))
    } ?: noData
    val latencyText = formatMeasurementLatency(latency, locale)
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if (maxWidth >= 250.dp && LocalDensity.current.fontScale <= 1.3f) {
            Row(horizontalArrangement = Arrangement.spacedBy(SignalSpacing.Small)) {
                CardMetric(R.string.map_card_upload, uploadText, Modifier.weight(1f).testTag("card_upload_value"))
                CardMetric(R.string.map_card_latency, latencyText, Modifier.weight(1f).testTag("card_latency_value"))
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(SignalSpacing.Small)) {
                CardMetric(R.string.map_card_upload, uploadText, Modifier.fillMaxWidth().testTag("card_upload_value"))
                CardMetric(R.string.map_card_latency, latencyText, Modifier.fillMaxWidth().testTag("card_latency_value"))
            }
        }
    }
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(SignalSpacing.Medium),
        verticalArrangement = Arrangement.spacedBy(SignalSpacing.Tiny)
    ) {
        Text(stringResource(R.string.map_count, data.measurementCount), style = MaterialTheme.typography.labelMedium)
        Text(stringResource(R.string.map_installations, installations), style = MaterialTheme.typography.labelMedium)
    }
    (data as? WifiHeatmapAggregate)?.medianRssi?.takeIf { it.isFinite() }?.let { rssi ->
        var expanded by rememberSaveable { mutableStateOf(false) }
        TextButton(
            onClick = { expanded = !expanded },
            modifier = Modifier.heightIn(min = SignalSpacing.TouchTarget)
        ) {
            Text(stringResource(if (expanded) R.string.map_card_rssi_hide else R.string.map_card_rssi_show))
        }
        if (expanded) {
            Text(stringResource(R.string.map_card_rssi_value, formatMeasurementValue(rssi, locale)))
        }
    }
}

@Composable
private fun CardMetric(label: Int, value: String, modifier: Modifier) {
    Surface(modifier, shape = MaterialTheme.shapes.small, color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.padding(SignalSpacing.Small), verticalArrangement = Arrangement.spacedBy(SignalSpacing.Tiny)) {
            Text(stringResource(label), style = MaterialTheme.typography.labelMedium)
            Text(value, style = MaterialTheme.typography.bodyMedium)
        }
    }
}
