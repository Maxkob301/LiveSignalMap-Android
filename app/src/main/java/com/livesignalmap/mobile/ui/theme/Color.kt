package com.livesignalmap.mobile.ui.theme

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color

internal val LightColorScheme = lightColorScheme(
    primary = Color(0xFF2563EB),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE0EAFF),
    onPrimaryContainer = Color(0xFF163C88),
    secondary = Color(0xFF405873),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE7EEF8),
    onSecondaryContainer = Color(0xFF273D57),
    tertiary = Color(0xFF38615D),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFDBF0EC),
    onTertiaryContainer = Color(0xFF204944),
    background = Color(0xFFF4F6FA),
    onBackground = Color(0xFF172033),
    surface = Color.White,
    onSurface = Color(0xFF172033),
    surfaceVariant = Color(0xFFEDF2F8),
    onSurfaceVariant = Color(0xFF64748B),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFF4F6FA),
    surfaceContainer = Color(0xFFEDF2F8),
    surfaceContainerHigh = Color(0xFFE8EEF6),
    surfaceContainerHighest = Color(0xFFE2E8F0),
    outline = Color(0xFF728197),
    outlineVariant = Color(0xFFE2E8F0),
    error = Color(0xFFB4232D),
    onError = Color.White,
    errorContainer = Color(0xFFFFE6E7),
    onErrorContainer = Color(0xFF84202B),
    inverseSurface = Color(0xFF273347),
    inverseOnSurface = Color(0xFFF4F6FA),
    inversePrimary = Color(0xFFA8C5FF)
)

internal val DarkColorScheme = darkColorScheme(
    primary = Color(0xFFA8C5FF),
    onPrimary = Color(0xFF0C3378),
    primaryContainer = Color(0xFF1F4285),
    onPrimaryContainer = Color(0xFFDFE9FF),
    secondary = Color(0xFFB5C9E2),
    onSecondary = Color(0xFF233850),
    secondaryContainer = Color(0xFF263B55),
    onSecondaryContainer = Color(0xFFDCE8F9),
    tertiary = Color(0xFFA8CDC7),
    onTertiary = Color(0xFF193C37),
    tertiaryContainer = Color(0xFF2C504B),
    onTertiaryContainer = Color(0xFFCAEBE6),
    background = Color(0xFF101722),
    onBackground = Color(0xFFE9EFF8),
    surface = Color(0xFF192333),
    onSurface = Color(0xFFE9EFF8),
    surfaceVariant = Color(0xFF26364B),
    onSurfaceVariant = Color(0xFFB2C0D4),
    surfaceContainerLowest = Color(0xFF101722),
    surfaceContainerLow = Color(0xFF192333),
    surfaceContainer = Color(0xFF202C3E),
    surfaceContainerHigh = Color(0xFF263347),
    surfaceContainerHighest = Color(0xFF2C3B50),
    outline = Color(0xFF899AB0),
    outlineVariant = Color(0xFF36465C),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690F1A),
    errorContainer = Color(0xFF54242C),
    onErrorContainer = Color(0xFFFFDAD6),
    inverseSurface = Color(0xFFE9EFF8),
    inverseOnSurface = Color(0xFF253246),
    inversePrimary = Color(0xFF2563EB)
)

internal object HeatmapColors {
    val Good = Color(0xFF4CAF50)
    val Medium = Color(0xFFFFC107)
    val Poor = Color(0xFFF44336)
}

internal data class StatusColors(val background: Color, val content: Color)

internal data class SignalColors(
    val synced: StatusColors,
    val pending: StatusColors,
    val mutedOnTint: Color
)

internal val LightSignalColors = SignalColors(
    synced = StatusColors(Color(0xFFE3F4E9), Color(0xFF11623C)),
    pending = StatusColors(Color(0xFFFFEFCF), Color(0xFF754600)),
    mutedOnTint = Color(0xFF52627A)
)

internal val DarkSignalColors = SignalColors(
    synced = StatusColors(Color(0xFF1A3D31), Color(0xFFA9E2C2)),
    pending = StatusColors(Color(0xFF47341C), Color(0xFFFFD992)),
    mutedOnTint = Color(0xFFB2C0D4)
)
