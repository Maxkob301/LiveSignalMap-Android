package com.livesignalmap.mobile.ui.theme

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color

private val BrandBlue = Color(0xFF1E3A8A)
private val LightCard = Color(0xFFF1F5F9)
private val LightRaised = Color(0xFFE2E8F0)
private val LightText = Color(0xFF0F172A)
private val LightSecondaryText = Color(0xFF475569)
private val DarkBackground = Color(0xFF0A1628)
private val DarkCard = Color(0xFF152238)
private val DarkRaised = Color(0xFF1E2D45)
private val DarkAccent = Color(0xFFBFDBFE)
private val DarkSecondaryText = Color(0xFF9DA4B0)

internal val LightColorScheme = lightColorScheme(
    primary = BrandBlue,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDBEAFE),
    onPrimaryContainer = BrandBlue,
    secondary = LightSecondaryText,
    onSecondary = Color.White,
    secondaryContainer = LightRaised,
    onSecondaryContainer = LightText,
    tertiary = Color(0xFF0F766E),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFCCFBF1),
    onTertiaryContainer = Color(0xFF134E4A),
    background = Color.White,
    onBackground = LightText,
    surface = LightCard,
    onSurface = LightText,
    surfaceVariant = LightRaised,
    onSurfaceVariant = LightSecondaryText,
    surfaceDim = LightRaised,
    surfaceBright = Color.White,
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = LightCard,
    surfaceContainer = LightCard,
    surfaceContainerHigh = LightRaised,
    surfaceContainerHighest = LightRaised,
    outline = Color(0xFF64748B),
    outlineVariant = Color(0xFFCBD5E1),
    error = Color(0xFFB91C1C),
    onError = Color.White,
    errorContainer = Color(0xFFFEE2E2),
    onErrorContainer = Color(0xFF7F1D1D),
    inverseSurface = DarkRaised,
    inverseOnSurface = Color.White,
    inversePrimary = DarkAccent
)

internal val DarkColorScheme = darkColorScheme(
    primary = DarkAccent,
    onPrimary = DarkBackground,
    primaryContainer = BrandBlue,
    onPrimaryContainer = Color.White,
    secondary = DarkSecondaryText,
    onSecondary = DarkBackground,
    secondaryContainer = DarkRaised,
    onSecondaryContainer = Color.White,
    tertiary = Color(0xFF5EEAD4),
    onTertiary = DarkBackground,
    tertiaryContainer = Color(0xFF134E4A),
    onTertiaryContainer = Color(0xFFCCFBF1),
    background = DarkBackground,
    onBackground = Color.White,
    surface = DarkCard,
    onSurface = Color.White,
    surfaceVariant = DarkRaised,
    onSurfaceVariant = DarkSecondaryText,
    surfaceDim = DarkBackground,
    surfaceBright = DarkRaised,
    surfaceContainerLowest = DarkBackground,
    surfaceContainerLow = DarkCard,
    surfaceContainer = DarkCard,
    surfaceContainerHigh = DarkRaised,
    surfaceContainerHighest = DarkRaised,
    outline = Color(0xFF7C879A),
    outlineVariant = Color(0xFF6B7280),
    error = Color(0xFFFECACA),
    onError = Color(0xFF7F1D1D),
    errorContainer = Color(0xFF7F1D1D),
    onErrorContainer = Color(0xFFFECACA),
    inverseSurface = LightRaised,
    inverseOnSurface = LightText,
    inversePrimary = BrandBlue
)

internal data class HeatmapColors(val high: Color, val medium: Color, val low: Color, val neutral: Color)

internal data class StatusColors(val background: Color, val content: Color)

internal data class MapRegionColors(val fill: Color, val outline: Color)

internal data class ChartColors(
    val measurements: Color,
    val mean: Color,
    val movingAverage: Color,
    val grid: Color
)

internal data class SignalColors(
    val synced: StatusColors,
    val pending: StatusColors,
    val warning: StatusColors,
    val selectedNavigationLabel: Color,
    val mutedOnTint: Color,
    val decorative: Color,
    val heatmap: HeatmapColors,
    val unmonitoredRegion: MapRegionColors,
    val chart: ChartColors
)

internal val LightSignalColors = SignalColors(
    synced = StatusColors(Color(0xFFE3F4E9), Color(0xFF11623C)),
    pending = StatusColors(Color(0xFFFFEFCF), Color(0xFF754600)),
    warning = StatusColors(Color(0xFFFFEFCF), Color(0xFF754600)),
    selectedNavigationLabel = BrandBlue,
    mutedOnTint = LightSecondaryText,
    decorative = Color(0xFF94A3B8),
    heatmap = HeatmapColors(Color(0xFF166534), Color(0xFF854D0E), Color(0xFFB91C1C), Color(0xFF475569)),
    unmonitoredRegion = MapRegionColors(LightRaised, Color(0xFF748398)),
    chart = ChartColors(
        measurements = Color(0xFF1D4ED8),
        mean = LightSecondaryText,
        movingAverage = Color(0xFF0F766E),
        grid = Color(0xFFCBD5E1)
    )
)

internal val DarkSignalColors = SignalColors(
    synced = StatusColors(Color(0xFF1A3D31), Color(0xFFA9E2C2)),
    pending = StatusColors(Color(0xFF47341C), Color(0xFFFFD992)),
    warning = StatusColors(Color(0xFF47341C), Color(0xFFFFD992)),
    selectedNavigationLabel = Color.White,
    mutedOnTint = DarkSecondaryText,
    decorative = Color(0xFF6B7280),
    heatmap = HeatmapColors(Color(0xFF4ADE80), Color(0xFFFBBF24), Color(0xFFF87171), Color(0xFF9CA3AF)),
    unmonitoredRegion = MapRegionColors(DarkCard, DarkColorScheme.outlineVariant),
    chart = ChartColors(
        measurements = Color(0xFF93C5FD),
        mean = DarkSecondaryText,
        movingAverage = Color(0xFF5EEAD4),
        grid = Color(0xFF6B7280)
    )
)
