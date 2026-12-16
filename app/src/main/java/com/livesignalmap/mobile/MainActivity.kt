package com.livesignalmap.mobile

import android.animation.ValueAnimator
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.os.Bundle
import android.view.WindowInsetsController
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.tappableElement
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.livesignalmap.mobile.data.AppTheme
import com.livesignalmap.mobile.ui.screens.MainScreen
import com.livesignalmap.mobile.ui.screens.OnboardingScreen
import com.livesignalmap.mobile.ui.theme.DarkColorScheme
import com.livesignalmap.mobile.ui.theme.LightColorScheme
import com.livesignalmap.mobile.ui.theme.LiveSignalMapTheme
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private var lightStatusBar: Boolean? = null
    private var lightNavigationBar: Boolean = false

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
                applySystemBarAppearance()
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
            val systemDark = isSystemInDarkTheme()
            val dark = when (theme) {
                AppTheme.SYSTEM -> systemDark
                AppTheme.LIGHT -> false
                AppTheme.DARK -> true
            }
            LiveSignalMapTheme(darkTheme = dark) {
                val background = MaterialTheme.colorScheme.background.toArgb()
                var navigationProtection: Modifier = Modifier
                var lightNavigation = !dark
                if (Build.VERSION.SDK_INT == Build.VERSION_CODES.VANILLA_ICE_CREAM && dark != systemDark) {
                    val tappable = WindowInsets.tappableElement
                    val navigation = WindowInsets.navigationBars
                    val density = LocalDensity.current
                    val direction = LocalLayoutDirection.current
                    val left = minOf(tappable.getLeft(density, direction), navigation.getLeft(density, direction))
                    val right = minOf(tappable.getRight(density, direction), navigation.getRight(density, direction))
                    val bottom = minOf(tappable.getBottom(density), navigation.getBottom(density))
                    if (left > 0 || right > 0 || bottom > 0) {
                        // The Android 15 Taskbar can tint its buttons according to the system theme.
                        val color = if (systemDark) DarkColorScheme.surface else LightColorScheme.surface
                        lightNavigation = !systemDark
                        navigationProtection = Modifier.drawWithContent {
                            drawContent()
                            if (left > 0) drawRect(color, size = Size(left.toFloat(), size.height))
                            if (right > 0) {
                                drawRect(color, Offset(size.width - right, 0f), Size(right.toFloat(), size.height))
                            }
                            if (bottom > 0) {
                                drawRect(color, Offset(0f, size.height - bottom), Size(size.width, bottom.toFloat()))
                            }
                        }
                    }
                }
                SideEffect {
                    if ((window.decorView.background as? ColorDrawable)?.color != background) {
                        window.setBackgroundDrawable(ColorDrawable(background))
                    }
                    lightStatusBar = !dark
                    lightNavigationBar = lightNavigation
                    applySystemBarAppearance()
                }
                Box(Modifier.fillMaxSize().then(navigationProtection)) {
                    if (showOnboarding) {
                        OnboardingScreen(onComplete = app::completeOnboarding)
                    } else {
                        MainScreen(theme, preferences::selectTheme)
                    }
                }
            }
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) applySystemBarAppearance()
    }

    private fun applySystemBarAppearance() {
        val lightStatus = lightStatusBar ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val status = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
            val navigation = WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
            val appearance = (if (lightStatus) status else 0) or (if (lightNavigationBar) navigation else 0)
            window.decorView.windowInsetsController?.setSystemBarsAppearance(
                appearance,
                status or navigation
            )
        } else {
            WindowCompat.getInsetsController(window, window.decorView).apply {
                isAppearanceLightStatusBars = lightStatus
                isAppearanceLightNavigationBars = lightNavigationBar
            }
        }
    }
}

private fun AppTheme.startingTheme(): Int = when (this) {
    AppTheme.SYSTEM -> R.style.Theme_LiveSignalMap_Starting
    AppTheme.LIGHT -> R.style.Theme_LiveSignalMap_Starting_Light
    AppTheme.DARK -> R.style.Theme_LiveSignalMap_Starting_Dark
}
