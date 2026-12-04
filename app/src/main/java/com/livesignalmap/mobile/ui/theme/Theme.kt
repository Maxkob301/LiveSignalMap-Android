package com.livesignalmap.mobile.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf

internal val LocalSignalColors = staticCompositionLocalOf { LightSignalColors }

@Composable
fun LiveSignalMapTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    CompositionLocalProvider(LocalSignalColors provides if (darkTheme) DarkSignalColors else LightSignalColors) {
        MaterialTheme(
            colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme,
            typography = SignalTypography,
            shapes = SignalShapes,
            content = content
        )
    }
}
