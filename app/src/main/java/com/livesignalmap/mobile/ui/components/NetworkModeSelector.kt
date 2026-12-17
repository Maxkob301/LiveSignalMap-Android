package com.livesignalmap.mobile.ui.components

import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import com.livesignalmap.mobile.R
import com.livesignalmap.mobile.ui.model.NetworkMode
import com.livesignalmap.mobile.ui.theme.SignalSpacing

@Composable
fun NetworkModeSelector(
    selectedMode: NetworkMode?,
    onModeSelected: (NetworkMode) -> Unit,
    modifier: Modifier = Modifier,
    mobileWeight: Float = 1f
) {
    val modes = listOf(
        NetworkMode.WIFI to R.string.measurement_wifi,
        NetworkMode.MOBILE to R.string.measurement_cellular
    )

    SingleChoiceSegmentedButtonRow(
        modifier = modifier.fillMaxWidth().height(IntrinsicSize.Min)
    ) {
        modes.forEachIndexed { index, (mode, title) ->
            SegmentedButton(
                modifier = Modifier.fillMaxHeight().heightIn(min = SignalSpacing.TouchTarget)
                    .weight(if (mode == NetworkMode.MOBILE) mobileWeight else 1f),
                selected = selectedMode == mode,
                onClick = { onModeSelected(mode) },
                shape = SegmentedButtonDefaults.itemShape(
                    index = index,
                    count = modes.size,
                    baseShape = MaterialTheme.shapes.small
                ),
                label = {
                    Text(stringResource(title), style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center)
                }
            )
        }
    }
}
