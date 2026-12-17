package com.livesignalmap.mobile.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.tooling.preview.Preview
import com.livesignalmap.mobile.R
import com.livesignalmap.mobile.ui.theme.LiveSignalMapTheme
import com.livesignalmap.mobile.ui.theme.LocalSignalColors
import com.livesignalmap.mobile.ui.theme.SignalSpacing

@Composable
internal fun ScreenHeading(title: String, modifier: Modifier = Modifier, subtitle: String? = null) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(SignalSpacing.Tiny)) {
        Text(
            text = title,
            modifier = Modifier.semantics { heading() },
            style = MaterialTheme.typography.headlineMedium
        )
        subtitle?.let {
            Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
internal fun SignalCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier.padding(SignalSpacing.Large),
            verticalArrangement = Arrangement.spacedBy(SignalSpacing.Medium),
            content = content
        )
    }
}

internal enum class SignalNoticeTone { INFO, WARNING, ERROR }

@Composable
internal fun SignalNotice(
    message: String,
    modifier: Modifier = Modifier,
    tone: SignalNoticeTone = SignalNoticeTone.INFO,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null
) {
    val colors = MaterialTheme.colorScheme
    val warning = LocalSignalColors.current.warning
    val (icon, background, foreground) = when (tone) {
        SignalNoticeTone.INFO -> Triple(Icons.Default.Info, colors.surfaceContainerHigh, colors.onSurface)
        SignalNoticeTone.WARNING -> Triple(Icons.Default.Warning, warning.background, warning.content)
        SignalNoticeTone.ERROR -> Triple(Icons.Default.ErrorOutline, colors.errorContainer, colors.onErrorContainer)
    }
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = background,
        contentColor = foreground
    ) {
        Column(Modifier.padding(SignalSpacing.Medium)) {
            Row(horizontalArrangement = Arrangement.spacedBy(SignalSpacing.Small)) {
                Icon(icon, contentDescription = null, modifier = Modifier.size(SignalSpacing.CompactIcon))
                Text(message, style = MaterialTheme.typography.bodyMedium)
            }
            if (actionLabel != null && onAction != null) {
                TextButton(
                    onClick = onAction,
                    modifier = Modifier.heightIn(min = SignalSpacing.TouchTarget),
                    colors = ButtonDefaults.textButtonColors(contentColor = foreground)
                ) { Text(actionLabel) }
            }
        }
    }
}

@Composable
internal fun SignalLoading(message: String, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(SignalSpacing.Medium)
    ) {
        CircularProgressIndicator(modifier = Modifier.size(SignalSpacing.CompactIcon), strokeWidth = 2.dp)
        Text(message, style = MaterialTheme.typography.bodyMedium)
    }
}

@Preview
@Preview(uiMode = android.content.res.Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun SignalCardPreview() {
    LiveSignalMapTheme {
        SignalCard {
            ScreenHeading(stringResource(R.string.measurement_heading), subtitle = stringResource(R.string.measurement_wifi))
            SignalNotice(stringResource(R.string.map_load_failed), tone = SignalNoticeTone.ERROR)
        }
    }
}
