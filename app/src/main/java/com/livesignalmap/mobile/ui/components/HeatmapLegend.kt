package com.livesignalmap.mobile.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.livesignalmap.mobile.R
import com.livesignalmap.mobile.ui.theme.HeatmapColors
import com.livesignalmap.mobile.ui.theme.SignalSpacing

@Composable
internal fun HeatmapLegend() {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.small,
        color = colors.surfaceContainer
    ) {
        Column(Modifier.padding(SignalSpacing.Small), verticalArrangement = Arrangement.spacedBy(SignalSpacing.Tiny)) {
            Text(stringResource(R.string.map_legend_metric), style = MaterialTheme.typography.labelLarge)
            val entries = listOf(
                R.string.map_legend_high to HeatmapColors.Good,
                R.string.map_legend_medium to HeatmapColors.Medium,
                R.string.map_legend_low to HeatmapColors.Poor,
                R.string.map_legend_no_data to HeatmapColors.NoData
            )
            for ((label, color) in entries) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(SignalSpacing.Small),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val swatch = Modifier.size(SignalSpacing.CompactIcon)
                    Box(if (label == R.string.map_legend_no_data) swatch.border(2.dp, color) else swatch.background(color))
                    Text(stringResource(label), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}
