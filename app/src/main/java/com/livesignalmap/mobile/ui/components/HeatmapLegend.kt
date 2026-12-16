package com.livesignalmap.mobile.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.livesignalmap.mobile.R
import com.livesignalmap.mobile.ui.mapper.NetworkQuality
import com.livesignalmap.mobile.ui.theme.LocalSignalColors
import com.livesignalmap.mobile.ui.theme.SignalSpacing

@Composable
internal fun HeatmapLegend() {
    val colors = MaterialTheme.colorScheme
    val heatmap = LocalSignalColors.current.heatmap
    val unmonitored = LocalSignalColors.current.unmonitoredRegion
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.small,
        color = colors.surfaceContainer
    ) {
        Column(Modifier.padding(SignalSpacing.Small), verticalArrangement = Arrangement.spacedBy(SignalSpacing.Tiny)) {
            Text(stringResource(R.string.map_legend_metric), style = MaterialTheme.typography.labelLarge)
            val entries = listOf(
                R.string.map_legend_high to NetworkQuality.HIGH,
                R.string.map_legend_medium to NetworkQuality.MEDIUM,
                R.string.map_legend_low to NetworkQuality.LOW,
                R.string.map_legend_no_data to NetworkQuality.NO_DATA
            )
            for ((label, quality) in entries) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(SignalSpacing.Small),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(SignalSpacing.Tiny),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        for (style in listOf(QualityIndicatorStyle.OVERVIEW, QualityIndicatorStyle.DETAIL)) {
                            val slot = style.dimensions(NetworkQuality.HIGH)
                            Box(Modifier.size(slot), contentAlignment = Alignment.Center) {
                                Canvas(Modifier.size(style.dimensions(quality))) {
                                    drawQualityIndicator(quality, heatmap, style)
                                }
                            }
                        }
                    }
                    Text(stringResource(label), style = MaterialTheme.typography.bodySmall)
                }
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(SignalSpacing.Small),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Canvas(Modifier.size(QualityIndicatorStyle.DETAIL.dimensions(NetworkQuality.HIGH))) {
                    drawRect(unmonitored.fill)
                    drawRect(unmonitored.outline, style = Stroke(width = 1.5.dp.toPx()))
                }
                Text(stringResource(R.string.map_outside_monitoring), style = MaterialTheme.typography.bodySmall)
            }
            Text(stringResource(R.string.map_legend_zoom_hint), style = MaterialTheme.typography.bodySmall)
        }
    }
}
