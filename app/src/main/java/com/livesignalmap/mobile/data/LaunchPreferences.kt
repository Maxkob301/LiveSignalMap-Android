package com.livesignalmap.mobile.data

import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal enum class AppTheme { SYSTEM, LIGHT, DARK }

internal class LaunchPreferences(
    private val preferences: SharedPreferences,
    hasExistingData: () -> Boolean
) {
    val needsOnboarding: Boolean = !preferences.getBoolean("onboarding_complete", false) &&
        !preferences.contains("app_mode") &&
        !preferences.contains("mlab_consent_notice_version") &&
        !preferences.contains("mlab_measurement_quota") &&
        !hasExistingData()

    private val selectedTheme = MutableStateFlow(
        AppTheme.entries.firstOrNull { it.name == preferences.getString("app_theme", null) }
            ?: AppTheme.SYSTEM
    )
    val theme = selectedTheme.asStateFlow()

    fun selectTheme(theme: AppTheme) {
        preferences.edit().putString("app_theme", theme.name).apply()
        selectedTheme.value = theme
    }

    fun saveOnboarding(mode: AppMode): Boolean = preferences.edit()
        .putString("app_mode", mode.name)
        .putBoolean("onboarding_complete", true)
        .commit()
}
