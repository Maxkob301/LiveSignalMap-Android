package com.livesignalmap.mobile

import android.animation.ValueAnimator
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.toArgb
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.livesignalmap.mobile.data.AppTheme
import com.livesignalmap.mobile.ui.screens.MainScreen
import com.livesignalmap.mobile.ui.screens.OnboardingScreen
import com.livesignalmap.mobile.ui.theme.LiveSignalMapTheme
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        val app = application as LiveSignalMapApplication
        val preferences = app.launchPreferences
        setTheme(preferences.theme.value.startingTheme())
        val startup = installSplashScreen()
        super.onCreate(savedInstanceState)
        WindowCompat.enableEdgeToEdge(window)

        startup.setOnExitAnimationListener { splash ->
            val removeSplash = {
                splash.remove()
                WindowCompat.enableEdgeToEdge(window)
            }
            if (ValueAnimator.areAnimatorsEnabled()) {
                splash.view.animate().alpha(0f).setDuration(320L)
                    .withEndAction { removeSplash() }.start()
            } else {
                removeSplash()
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            lifecycleScope.launch {
                preferences.theme.collect { splashScreen.setSplashScreenTheme(it.startingTheme()) }
            }
        }

        setContent {
            val theme by preferences.theme.collectAsStateWithLifecycle()
            val showOnboarding by app.showOnboarding.collectAsStateWithLifecycle()
            val dark = when (theme) {
                AppTheme.SYSTEM -> isSystemInDarkTheme()
                AppTheme.LIGHT -> false
                AppTheme.DARK -> true
            }
            LiveSignalMapTheme(darkTheme = dark) {
                val background = MaterialTheme.colorScheme.background.toArgb()
                SideEffect {
                    if ((window.decorView.background as? ColorDrawable)?.color != background) {
                        window.setBackgroundDrawable(ColorDrawable(background))
                    }
                    WindowCompat.getInsetsController(window, window.decorView).apply {
                        isAppearanceLightStatusBars = !dark
                        isAppearanceLightNavigationBars = !dark
                    }
                }
                if (showOnboarding) {
                    OnboardingScreen(onComplete = app::completeOnboarding)
                } else {
                    MainScreen(theme, preferences::selectTheme)
                }
            }
        }
    }
}

private fun AppTheme.startingTheme(): Int = when (this) {
    AppTheme.SYSTEM -> R.style.Theme_LiveSignalMap_Starting
    AppTheme.LIGHT -> R.style.Theme_LiveSignalMap_Starting_Light
    AppTheme.DARK -> R.style.Theme_LiveSignalMap_Starting_Dark
}
