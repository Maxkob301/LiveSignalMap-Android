package com.livesignalmap.mobile.ui.components

import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import com.livesignalmap.mobile.ui.model.NetworkMode

@Composable
fun NetworkModeSelector(
    selectedMode: NetworkMode,
    onModeSelected: (NetworkMode) -> Unit,
    modifier: Modifier = Modifier
) {
    val modes = listOf(
        NetworkMode.WIFI to "Wi-Fi",
        NetworkMode.MOBILE to "Мобильная сеть"
    )

    val enlargedText = LocalDensity.current.fontScale > 1.25f
    SingleChoiceSegmentedButtonRow(
        modifier = modifier.fillMaxWidth().then(if (enlargedText) Modifier.height(IntrinsicSize.Min) else Modifier)
    ) {
        modes.forEachIndexed { index, (mode, title) ->
            SegmentedButton(
                modifier = if (enlargedText) Modifier.fillMaxHeight() else Modifier,
                selected = selectedMode == mode,
                onClick = { onModeSelected(mode) },
                shape = SegmentedButtonDefaults.itemShape(
                    index = index,
                    count = modes.size
                ),
                label = {
                    if (enlargedText) {
                        Text(title, style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.Center,
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                    } else {
                        Text(title)
                    }
                }
            )
        }
    }
}
