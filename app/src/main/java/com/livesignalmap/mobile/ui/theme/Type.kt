package com.livesignalmap.mobile.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

private val defaults = Typography()

internal val SignalTypography = defaults.copy(
    headlineLarge = defaults.headlineLarge.copy(fontWeight = FontWeight.Bold),
    headlineMedium = defaults.headlineMedium.copy(fontWeight = FontWeight.Bold),
    headlineSmall = defaults.headlineSmall.copy(fontWeight = FontWeight.SemiBold),
    titleLarge = defaults.titleLarge.copy(fontWeight = FontWeight.SemiBold),
    titleMedium = defaults.titleMedium.copy(fontWeight = FontWeight.SemiBold),
    titleSmall = defaults.titleSmall.copy(fontWeight = FontWeight.SemiBold),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 20.sp),
    bodySmall = TextStyle(fontSize = 13.sp, lineHeight = 18.sp),
    labelLarge = defaults.labelLarge.copy(fontWeight = FontWeight.SemiBold)
)
