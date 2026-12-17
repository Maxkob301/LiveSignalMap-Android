package com.livesignalmap.mobile.ui.screens

import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.os.ParcelFileDescriptor
import android.util.Log
import androidx.annotation.StringRes
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.livesignalmap.mobile.BuildConfig
import com.livesignalmap.mobile.LiveSignalMapApplication
import com.livesignalmap.mobile.MainActivity
import com.livesignalmap.mobile.R
import com.livesignalmap.mobile.data.AppMode
import com.livesignalmap.mobile.data.AppTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

// Each first-launch test is run in a fresh process with cleared data for the isolated test package.
@RunWith(AndroidJUnit4::class)
class LaunchFlowTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app get() = instrumentation.targetContext.applicationContext as LiveSignalMapApplication
    private val preferences get() = app.getSharedPreferences("app_settings", Context.MODE_PRIVATE)

    @Test
    fun firstLaunchInDemo() = verifyFirstLaunch(AppMode.DEMO, R.string.settings_demo_mode, skip = true)

    @Test
    fun firstLaunchInMain() = verifyFirstLaunch(AppMode.MAIN, R.string.settings_main_mode, skip = false)

    private fun verifyFirstLaunch(mode: AppMode, @StringRes label: Int, skip: Boolean) {
        requireFixture("fresh")
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            node(R.string.onboarding_map).assertIsDisplayed()
            assertFalse(app.canSyncMeasurements())
            screenshot("onboarding-map")
            if (skip) {
                node(R.string.onboarding_skip).performScrollTo().performClick()
            } else {
                node(R.string.onboarding_next).performScrollTo().performClick()
                node(R.string.onboarding_speed).assertIsDisplayed()
                screenshot("onboarding-speed")
                node(R.string.onboarding_next).performScrollTo().performClick()
            }
            node(R.string.onboarding_start).performScrollTo().assertIsNotEnabled()
            node(label).performScrollTo().performClick().assertIsSelected()
            screenshot("onboarding-mode")
            node(R.string.onboarding_start).performScrollTo().performClick()
            compose.waitUntil(10_000) { preferences.getBoolean("onboarding_complete", false) }
            compose.waitUntil(10_000) { tab(R.string.settings_title).isDisplayed() }
            tab(R.string.settings_title).performClick()
            assertEquals(mode.name, preferences.getString("app_mode", null))
            assertEquals(mode == AppMode.MAIN, app.canSyncMeasurements())
            assertFalse(preferences.contains("mlab_consent_notice_version"))
            node(label).assertIsSelected()
            screenshot("settings")
            node(R.string.settings_theme_dark).performScrollTo().performClick().assertIsSelected()
            node(R.string.settings_mode).performScrollTo().assertIsDisplayed()
            screenshot("settings-dark")

            scenario.recreate()
            node(R.string.settings_theme_dark).performScrollTo().assertIsSelected()
            verifyPrivacy()
            compose.onNodeWithText(app.getString(R.string.settings_version, BuildConfig.VERSION_NAME))
                .performScrollTo().assertIsDisplayed()
            screenshot("settings-about")
        }
        ActivityScenario.launch(MainActivity::class.java).use {
            tab(R.string.settings_title).performClick()
            node(R.string.settings_theme_dark).performScrollTo().assertIsSelected()
            assertEquals(AppTheme.DARK.name, preferences.getString("app_theme", null))
        }
    }

    @Test
    fun existingPreferencesAreRetained() {
        requireFixture("legacy")
        assertEquals(AppMode.DEMO.name, preferences.getString("app_mode", null))
        assertTrue(preferences.getInt("mlab_consent_notice_version", 0) > 0)
        ActivityScenario.launch(MainActivity::class.java).use {
            tab(R.string.settings_title).performClick()
            node(R.string.settings_demo_mode).assertIsSelected()
            node(R.string.mlab_revoke_consent).performScrollTo().assertIsDisplayed()
            assertFalse(preferences.contains("onboarding_complete"))
            verifyPrivacy()
        }
    }

    @Test
    fun systemThemeChangeKeepsSettingsOpen() {
        requireFixture("legacy")
        val originalNight = shell("cmd uimode night").substringAfter(": ").trim()
        try {
            shell("cmd uimode night no")
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                tab(R.string.settings_title).performClick()
                node(R.string.settings_theme_system).performScrollTo().assertIsSelected()
                var original: MainActivity? = null
                scenario.onActivity { original = it }
                shell("cmd uimode night yes")
                compose.waitUntil(10_000) {
                    var dark = false
                    scenario.onActivity {
                        dark = it.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
                            Configuration.UI_MODE_NIGHT_YES
                    }
                    dark
                }
                scenario.onActivity { assertTrue(it === original) }
                node(R.string.settings_theme_system).assertIsSelected()
                screenshot("settings-system-dark")
            }
        } finally {
            shell("cmd uimode night $originalNight")
        }
    }

    private fun requireFixture(name: String) {
        assumeTrue(BuildConfig.LIVE_SIGNAL_MAP_BASE_URL.endsWith(".invalid/"))
        assumeTrue(InstrumentationRegistry.getArguments().getString("stage6Fixture") == name)
    }

    private fun shell(command: String): String =
        ParcelFileDescriptor.AutoCloseInputStream(instrumentation.uiAutomation.executeShellCommand(command))
            .bufferedReader().use { it.readText() }

    private fun verifyPrivacy() {
        node(R.string.mlab_view_terms).performScrollTo().performClick()
        node(R.string.mlab_notice_title).assertIsDisplayed()
        node(R.string.mlab_close).performClick()
        compose.runOnIdle { app.mLabConsent.remember() }
        node(R.string.mlab_revoke_consent).performScrollTo().performClick()
        node(R.string.mlab_no_remembered_consent).performScrollTo().assertIsDisplayed()
        assertFalse(preferences.contains("mlab_consent_notice_version"))
    }

    private fun node(@StringRes res: Int) = compose.onNodeWithText(app.getString(res))

    private fun tab(@StringRes res: Int) = app.getString(res).let { label ->
        compose.onNode(hasClickAction() and (hasText(label) or hasContentDescription(label)))
    }

    private fun screenshot(name: String) {
        if (InstrumentationRegistry.getArguments().getString("capture") != "true") return
        compose.waitForIdle()
        val bitmap = instrumentation.uiAutomation.takeScreenshot()
        app.openFileOutput("stage6-$name.png", Context.MODE_PRIVATE).use {
            check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
        }
        Log.i("Stage6", "Captured $name")
    }
}
