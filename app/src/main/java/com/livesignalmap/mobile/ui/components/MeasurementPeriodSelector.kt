package com.livesignalmap.mobile.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import com.livesignalmap.mobile.R
import com.livesignalmap.mobile.domain.model.MeasurementPeriod
import com.livesignalmap.mobile.ui.theme.SignalSpacing

@Composable
internal fun MeasurementPeriodSelector(
    period: MeasurementPeriod,
    onPeriod: (MeasurementPeriod) -> Unit,
    modifier: Modifier = Modifier
) {
    var expanded by remember { mutableStateOf(false) }
    Box(modifier) {
        OutlinedButton(
            onClick = { expanded = true },
            modifier = Modifier.fillMaxWidth().heightIn(min = SignalSpacing.TouchTarget),
            shape = MaterialTheme.shapes.small
        ) {
            Text(stringResource(period.label()), Modifier.weight(1f))
            Icon(Icons.Default.ArrowDropDown, contentDescription = null, modifier = Modifier.size(SignalSpacing.Icon))
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            MeasurementPeriod.entries.forEach { option ->
                val isSelected = option == period
                DropdownMenuItem(
                    modifier = Modifier.semantics { selected = isSelected },
                    text = { Text(stringResource(option.label())) },
                    trailingIcon = if (isSelected) {
                        { Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(SignalSpacing.CompactIcon)) }
                    } else null,
                    onClick = {
                        expanded = false
                        onPeriod(option)
                    }
                )
            }
        }
    }
}

internal fun MeasurementPeriod.label() = when (this) {
    MeasurementPeriod.LAST_24_HOURS -> R.string.map_period_24_hours
    MeasurementPeriod.LAST_7_DAYS -> R.string.map_period_7_days
    MeasurementPeriod.LAST_30_DAYS -> R.string.map_period_30_days
    MeasurementPeriod.ALL_TIME -> R.string.map_period_all_time
}
