package com.livesignalmap.mobile.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.livesignalmap.mobile.R
import com.livesignalmap.mobile.data.AppMode
import com.livesignalmap.mobile.ui.components.ScreenHeading
import com.livesignalmap.mobile.ui.components.SignalCard
import com.livesignalmap.mobile.ui.components.SignalNotice
import com.livesignalmap.mobile.ui.components.SignalNoticeTone
import com.livesignalmap.mobile.ui.theme.SignalSpacing
import kotlinx.coroutines.launch

private enum class OnboardingStep(val title: Int, val description: Int, val illustration: ImageVector) {
    MAP(R.string.onboarding_map, R.string.onboarding_map_description, Icons.Default.Map),
    SPEED(R.string.onboarding_speed, R.string.onboarding_speed_description, Icons.Default.Speed),
    MODE(R.string.settings_mode, R.string.onboarding_mode_description, Icons.Default.Tune)
}

@Composable
internal fun OnboardingScreen(onComplete: suspend (AppMode) -> Boolean) {
    var step by rememberSaveable { mutableStateOf(OnboardingStep.MAP) }
    var mode by rememberSaveable { mutableStateOf<AppMode?>(null) }
    var saving by remember { mutableStateOf(false) }
    var saveFailed by rememberSaveable { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val isModeStep = step == OnboardingStep.MODE
    val goBack = { step = OnboardingStep.entries[step.ordinal - 1] }
    BackHandler(enabled = step != OnboardingStep.MAP) {
        if (!saving) goBack()
    }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Box(
            Modifier.windowInsetsPadding(WindowInsets.safeDrawing).fillMaxSize(),
            contentAlignment = Alignment.Center
        ) {
            key(step) {
                Column(
                    Modifier.widthIn(max = 480.dp).fillMaxWidth()
                        .verticalScroll(rememberScrollState()).padding(SignalSpacing.Large),
                    verticalArrangement = Arrangement.spacedBy(SignalSpacing.Large)
                ) {
                    Text(stringResource(R.string.app_name), style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.primary)
                    Surface(
                        shape = MaterialTheme.shapes.extraLarge,
                        color = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                    ) {
                        Icon(
                            step.illustration,
                            contentDescription = null,
                            modifier = Modifier.padding(if (isModeStep) SignalSpacing.Small else SignalSpacing.Large)
                                .size(if (isModeStep) 32.dp else 64.dp)
                        )
                    }
                    ScreenHeading(stringResource(step.title), subtitle = stringResource(step.description))
                    if (isModeStep) {
                        SignalCard { ModeOptions(mode, { mode = it }, enabled = !saving) }
                        if (saveFailed) {
                            SignalNotice(stringResource(R.string.onboarding_save_failed), tone = SignalNoticeTone.ERROR)
                        }
                    }
                    Button(
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !saving && (!isModeStep || mode != null),
                        onClick = {
                            if (isModeStep) {
                                val choice = checkNotNull(mode)
                                saving = true
                                scope.launch {
                                    saveFailed = !onComplete(choice)
                                    saving = false
                                }
                            } else {
                                step = OnboardingStep.entries[step.ordinal + 1]
                            }
                        }
                    ) {
                        Text(stringResource(if (isModeStep) R.string.onboarding_start else R.string.onboarding_next))
                    }
                    if (isModeStep) {
                        TextButton(onClick = goBack, enabled = !saving, modifier = Modifier.fillMaxWidth()) {
                            Text(stringResource(R.string.onboarding_back))
                        }
                    } else {
                        TextButton(onClick = { step = OnboardingStep.MODE }, modifier = Modifier.fillMaxWidth()) {
                            Text(stringResource(R.string.onboarding_skip))
                        }
                    }
                }
            }
        }
    }
}
