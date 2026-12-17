package com.livesignalmap.mobile.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.livesignalmap.mobile.R

private val Inter = FontFamily(
    Font(R.font.inter_regular, FontWeight.Normal),
    Font(R.font.inter_medium, FontWeight.Medium),
    Font(R.font.inter_semibold, FontWeight.SemiBold),
    Font(R.font.inter_bold, FontWeight.Bold)
)

private fun interStyle(size: Int, lineHeight: Int, weight: FontWeight) = TextStyle(
    fontFamily = Inter,
    fontSize = size.sp,
    lineHeight = lineHeight.sp,
    fontWeight = weight
)

// For auxiliary annotations only. Material labelSmall is also used for navigation.
internal val SignalAuxiliaryLabel = interStyle(10, 14, FontWeight.Medium)

internal val SignalTypography = Typography(
    displayLarge = interStyle(57, 64, FontWeight.Bold),
    displayMedium = interStyle(45, 52, FontWeight.Bold),
    displaySmall = interStyle(36, 44, FontWeight.Bold),
    headlineLarge = interStyle(32, 40, FontWeight.Bold),
    headlineMedium = interStyle(24, 32, FontWeight.Bold),
    headlineSmall = interStyle(18, 26, FontWeight.SemiBold),
    titleLarge = interStyle(18, 26, FontWeight.SemiBold),
    titleMedium = interStyle(16, 24, FontWeight.SemiBold),
    titleSmall = interStyle(14, 20, FontWeight.SemiBold),
    bodyLarge = interStyle(16, 24, FontWeight.Normal),
    bodyMedium = interStyle(14, 20, FontWeight.Normal),
    bodySmall = interStyle(12, 16, FontWeight.Normal),
    labelLarge = interStyle(14, 20, FontWeight.Medium),
    labelMedium = interStyle(12, 16, FontWeight.Normal),
    labelSmall = interStyle(12, 16, FontWeight.Normal)
)