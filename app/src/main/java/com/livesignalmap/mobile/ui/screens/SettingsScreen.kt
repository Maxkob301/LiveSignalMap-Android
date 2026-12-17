package com.livesignalmap.mobile.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.livesignalmap.mobile.BuildConfig
import com.livesignalmap.mobile.R
import com.livesignalmap.mobile.data.AppMode
import com.livesignalmap.mobile.data.AppTheme
import com.livesignalmap.mobile.ui.components.ScreenHeading
import com.livesignalmap.mobile.ui.components.SignalCard
import com.livesignalmap.mobile.ui.measurement.MeasurementViewModel
import com.livesignalmap.mobile.ui.theme.SignalSpacing

@Composable
internal fun SettingsScreen(
    modifier: Modifier,
    mode: AppMode,
    onModeSelected: (AppMode) -> Unit,
    theme: AppTheme,
    onThemeSelected: (AppTheme) -> Unit,
    measurementViewModel: MeasurementViewModel
) {
    val consentRemembered by measurementViewModel.mLabConsentRemembered.collectAsStateWithLifecycle()
    var showTerms by rememberSaveable { mutableStateOf(false) }
    if (showTerms) MLabConsentDialog(onDismiss = { showTerms = false })

    Column(
        modifier = modifier.verticalScroll(rememberScrollState()).padding(SignalSpacing.Medium),
        verticalArrangement = Arrangement.spacedBy(SignalSpacing.Medium)
    ) {
        ScreenHeading(stringResource(R.string.settings_title))
        SignalCard {
            SettingsSection(R.string.settings_mode)
            ModeOptions(mode, onModeSelected)
        }
        SignalCard {
            SettingsSection(R.string.settings_appearance)
            Column(Modifier.selectableGroup()) {
                ThemeOption(AppTheme.SYSTEM, R.string.settings_theme_system, theme, onThemeSelected)
                ThemeOption(AppTheme.LIGHT, R.string.settings_theme_light, theme, onThemeSelected)
                ThemeOption(AppTheme.DARK, R.string.settings_theme_dark, theme, onThemeSelected)
            }
        }
        SignalCard {
            SettingsSection(R.string.settings_privacy)
            Text(
                stringResource(if (consentRemembered) R.string.mlab_revocation_effect else R.string.mlab_no_remembered_consent),
                style = MaterialTheme.typography.bodyMedium
            )
            TextButton(onClick = { showTerms = true }) { Text(stringResource(R.string.mlab_view_terms)) }
            if (consentRemembered) {
                TextButton(onClick = measurementViewModel::revokeMLabConsent) {
                    Text(stringResource(R.string.mlab_revoke_consent))
                }
            }
        }
        SignalCard {
            SettingsSection(R.string.settings_about)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(SignalSpacing.Medium)
            ) {
                Image(painterResource(R.drawable.brand_mark), null, Modifier.size(48.dp))
                Column {
                    Text(stringResource(R.string.app_name), style = MaterialTheme.typography.titleMedium)
                    Text(stringResource(R.string.settings_version, BuildConfig.VERSION_NAME))
                }
            }
            Text(stringResource(R.string.settings_description), style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun SettingsSection(title: Int) {
    Text(
        stringResource(title),
        modifier = Modifier.semantics { heading() },
        style = MaterialTheme.typography.titleLarge
    )
}

@Composable
internal fun ModeOptions(selected: AppMode?, onSelect: (AppMode) -> Unit, enabled: Boolean = true) {
    Column(Modifier.selectableGroup()) {
        PreferenceOption(R.string.settings_main_mode, selected == AppMode.MAIN, { onSelect(AppMode.MAIN) },
            R.string.settings_main_description, enabled)
        PreferenceOption(R.string.settings_demo_mode, selected == AppMode.DEMO, { onSelect(AppMode.DEMO) },
            R.string.settings_demo_description, enabled)
    }
}

@Composable
private fun ThemeOption(theme: AppTheme, title: Int, selected: AppTheme, onSelect: (AppTheme) -> Unit) {
    PreferenceOption(title, theme == selected, { onSelect(theme) })
}

@Composable
private fun PreferenceOption(
    title: Int,
    selected: Boolean,
    onClick: () -> Unit,
    description: Int? = null,
    enabled: Boolean = true
) {
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = SignalSpacing.TouchTarget)
            .selectable(selected, enabled = enabled, role = Role.RadioButton, onClick = onClick)
            .padding(vertical = SignalSpacing.Small),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(SignalSpacing.Medium)
    ) {
        RadioButton(selected = selected, onClick = null, enabled = enabled)
        Column(Modifier.weight(1f)) {
            Text(stringResource(title), style = MaterialTheme.typography.titleMedium)
            if (description != null) {
                Text(
                    stringResource(description),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
