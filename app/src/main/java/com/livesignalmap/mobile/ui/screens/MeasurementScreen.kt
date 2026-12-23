
package com.livesignalmap.mobile.ui.screens

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.AlertDialog
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.tooling.preview.Preview
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.livesignalmap.mobile.R
import com.livesignalmap.mobile.data.AppMode
import com.livesignalmap.mobile.data.local.entity.MeasurementEntity
import com.livesignalmap.mobile.domain.model.MeasurementMappingStatus
import com.livesignalmap.mobile.domain.model.MeasurementNetworkValidationResult
import com.livesignalmap.mobile.domain.model.MeasurementSyncFailure
import com.livesignalmap.mobile.domain.model.MeasurementSyncStatus
import com.livesignalmap.mobile.domain.model.CampusLocationStatus
import com.livesignalmap.mobile.domain.model.LocalOnlyReason
import com.livesignalmap.mobile.domain.model.NetworkTransport
import com.livesignalmap.mobile.domain.model.NetworkState
import com.livesignalmap.mobile.domain.validation.MeasurementNetworkValidator
import com.livesignalmap.mobile.ui.components.ScreenHeading
import com.livesignalmap.mobile.ui.components.NetworkModeSelector
import com.livesignalmap.mobile.ui.components.SignalCard
import com.livesignalmap.mobile.ui.components.SignalNotice
import com.livesignalmap.mobile.ui.components.SignalNoticeTone
import com.livesignalmap.mobile.ui.measurement.MeasurementViewModel
import com.livesignalmap.mobile.ui.measurement.SpeedTestState
import com.livesignalmap.mobile.ui.model.NetworkMode
import com.livesignalmap.mobile.ui.theme.LiveSignalMapTheme
import com.livesignalmap.mobile.ui.theme.LocalSignalColors
import com.livesignalmap.mobile.ui.theme.SignalSpacing
import java.time.Instant
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
internal fun MeasurementScreen(
    viewModel: MeasurementViewModel,
    modifier: Modifier = Modifier,
    auditorium: AuditoriumSelection?,
    networkState: NetworkState,
    appMode: AppMode,
    auditoriumLabels: Map<Long, String>,
    directoryNotice: AuditoriumDirectoryNotice?,
    onRetryDirectory: () -> Unit,
    onClearAuditorium: () -> Unit,
    onChooseAuditorium: () -> Unit,
    onOpenStatistics: () -> Unit
) {
    val speedTestState by viewModel.speedTestState
        .collectAsStateWithLifecycle()

    val locale = LocalConfiguration.current.locales[0] ?: Locale.ROOT

    val context = LocalContext.current
    var locationRequested by rememberSaveable { mutableStateOf(false) }
    var waitingForPermission by rememberSaveable { mutableStateOf(false) }
    var showTerms by rememberSaveable { mutableStateOf(false) }
    var pendingAuditoriumId by rememberSaveable { mutableStateOf<Long?>(null) }
    val locationPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        if (waitingForPermission) {
            val requestedAuditoriumId = pendingAuditoriumId
            waitingForPermission = false
            pendingAuditoriumId = null
            viewModel.startMeasurement(requestedAuditoriumId)
        }
    }

    val startMeasurement: () -> Unit = {
        if (!waitingForPermission) {
            viewModel.resetMeasurement()
            val auditoriumId = auditorium?.auditoriumId
            if (!locationRequested &&
                context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) !=
                PackageManager.PERMISSION_GRANTED &&
                viewModel.canRequestLocationPermission()
            ) {
                locationRequested = true
                waitingForPermission = true
                pendingAuditoriumId = auditoriumId
                locationPermission.launch(
                    arrayOf(
                        Manifest.permission.ACCESS_FINE_LOCATION,
                        Manifest.permission.ACCESS_COARSE_LOCATION
                    )
                )
            } else {
                viewModel.startMeasurement(auditoriumId)
            }
        }
    }

    (speedTestState as? SpeedTestState.ConfirmMLabConsent)?.let { prompt ->
        key(prompt) {
            MLabConsentDialog(
                onDismiss = { viewModel.respondToMLabConsent(prompt, null) },
                onAccept = { viewModel.respondToMLabConsent(prompt, it) }
            )
        }
    }

    if (showTerms && speedTestState !is SpeedTestState.ConfirmMLabConsent) {
        MLabConsentDialog(onDismiss = { showTerms = false })
    }

    (speedTestState as? SpeedTestState.ConfirmLocal)?.let { pending ->
        val outside = pending.check.status == CampusLocationStatus.OUTSIDE
        AlertDialog(
            onDismissRequest = viewModel::cancelMeasurement,
            title = {
                Text(stringResource(
                    if (outside) R.string.measurement_outside_title else R.string.measurement_unknown_title
                ))
            },
            text = {
                Column(
                    Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(SignalSpacing.Small)
                ) {
                    if (!outside) pending.check.reason?.let { Text(localOnlyReasonText(it)) }
                    Text(stringResource(R.string.measurement_local_dialog_message))
                }
            },
            confirmButton = {
                TextButton(onClick = viewModel::confirmLocalMeasurement, modifier = Modifier.heightIn(min = SignalSpacing.TouchTarget)) {
                    Text(stringResource(R.string.measurement_continue))
                }
            },
            dismissButton = {
                TextButton(onClick = viewModel::cancelMeasurement, modifier = Modifier.heightIn(min = SignalSpacing.TouchTarget)) {
                    Text(stringResource(R.string.measurement_cancel_confirmation))
                }
            }
        )
    }

    val state = speedTestState
    val waiting = waitingForPermission || state == SpeedTestState.CheckingLocation ||
        state == SpeedTestState.Running || state == SpeedTestState.Saving ||
        state is SpeedTestState.ConfirmLocal || state is SpeedTestState.ConfirmMLabConsent
    val selectNetwork: () -> Unit = {
        try {
            val action = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) Settings.Panel.ACTION_INTERNET_CONNECTIVITY
                else Settings.ACTION_WIRELESS_SETTINGS
            context.startActivity(Intent(action))
        } catch (_: ActivityNotFoundException) {
            context.startActivity(Intent(Settings.ACTION_SETTINGS))
        }
    }

    val scrollState = rememberScrollState()
    val scope = rememberCoroutineScope()
    val newMeasurement: () -> Unit = {
        viewModel.resetMeasurement()
        scope.launch { scrollState.scrollTo(0) }
    }

    Box(modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(
            modifier = Modifier.widthIn(max = SignalSpacing.ContentWidth).fillMaxSize()
                .testTag("measurement_screen").verticalScroll(scrollState).padding(SignalSpacing.Large),
            verticalArrangement = Arrangement.spacedBy(SignalSpacing.Large)
        ) {
            ScreenHeading(stringResource(R.string.measurement_heading))
            if (appMode == AppMode.DEMO) {
                SignalNotice(stringResource(R.string.measurement_demo_notice), tone = SignalNoticeTone.INFO)
            }
            if (networkState.isVpnActive && state !is SpeedTestState.Error) {
                SignalNotice(stringResource(R.string.measurement_vpn_notice), tone = SignalNoticeTone.WARNING)
            }
            if (!waiting && state !is SpeedTestState.Success) {
                MeasurementConnection(networkState.transport, selectNetwork)
            }
            if (state !is SpeedTestState.Success) {
                MeasurementAuditorium(auditorium, directoryNotice, !waitingForPermission,
                    onChooseAuditorium, onClearAuditorium, onRetryDirectory)
            }
            MeasurementControls(state, locale, auditoriumLabels, !waitingForPermission,
                startMeasurement, viewModel::cancelMeasurement, newMeasurement, onOpenStatistics,
                networkReady = MeasurementNetworkValidator.validate(networkState) == MeasurementNetworkValidationResult.ALLOWED)
            if (!waiting && state !is SpeedTestState.Success) {
                Column(verticalArrangement = Arrangement.spacedBy(SignalSpacing.Tiny)) {
                    Text(stringResource(R.string.measurement_mlab_summary), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { showTerms = true }, modifier = Modifier.heightIn(min = SignalSpacing.TouchTarget)) {
                        Text(stringResource(R.string.mlab_view_terms))
                    }
                }
            }
        }
    }
}

@Composable
private fun MeasurementConnection(transport: NetworkTransport, onOpenNetworkSettings: () -> Unit) {
    val currentMode = when (transport) {
        NetworkTransport.WIFI -> NetworkMode.WIFI
        NetworkTransport.CELLULAR -> NetworkMode.MOBILE
        else -> null
    }
    Column(verticalArrangement = Arrangement.spacedBy(SignalSpacing.Small)) {
        Text(stringResource(R.string.measurement_connection), style = MaterialTheme.typography.labelLarge)
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            NetworkModeSelector(
                selectedMode = currentMode,
                onModeSelected = { if (it != currentMode) onOpenNetworkSettings() },
                modifier = Modifier.testTag("measurement_network_selector"),
                mobileWeight = if (maxWidth < 300.dp || LocalDensity.current.fontScale > 1.3f) 1.55f else 1f
            )
        }
        val note = when (transport) {
            NetworkTransport.NONE -> R.string.measurement_disconnected
            NetworkTransport.WIFI, NetworkTransport.CELLULAR -> R.string.measurement_change_network
            else -> R.string.measurement_no_supported_network
        }
        Text(stringResource(note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MeasurementAuditorium(
    auditorium: AuditoriumSelection?,
    directoryNotice: AuditoriumDirectoryNotice?,
    enabled: Boolean,
    onChoose: () -> Unit,
    onClear: () -> Unit,
    onRetry: () -> Unit
) {
    SignalCard {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(SignalSpacing.Small)) {
            Icon(Icons.Default.LocationOn, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                if (auditorium == null) stringResource(R.string.measurement_without_auditorium)
                else stringResource(R.string.measurement_selected_auditorium,
                    auditorium.label ?: stringResource(R.string.measurement_unnamed_room)),
                style = MaterialTheme.typography.bodyMedium
            )
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(SignalSpacing.Small)) {
            TextButton(onClick = onChoose, enabled = enabled, modifier = Modifier.heightIn(min = SignalSpacing.TouchTarget)) {
                Text(stringResource(R.string.measurement_choose_auditorium))
            }
            if (auditorium != null) {
                TextButton(onClick = onClear, enabled = enabled, modifier = Modifier.heightIn(min = SignalSpacing.TouchTarget)) {
                    Text(stringResource(R.string.measurement_clear_auditorium))
                }
            }
        }
        directoryNotice?.let { AuditoriumDirectoryMessage(it, onRetry) }
    }
}

@Composable
internal fun MeasurementControls(
    state: SpeedTestState,
    locale: Locale,
    auditoriumLabels: Map<Long, String>,
    canStart: Boolean,
    onStart: () -> Unit,
    onCancel: () -> Unit,
    onNewMeasurement: () -> Unit,
    onOpenStatistics: (() -> Unit)? = null,
    networkReady: Boolean = true
) {
    if (!canStart) {
        MeasurementProgress(R.string.measurement_requesting_permission)
        return
    }
    when (state) {
        SpeedTestState.Idle -> {
            SignalCard {
                BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    val compact = maxWidth < 280.dp || LocalDensity.current.fontScale > 1.3f
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(SignalSpacing.Small)
                    ) {
                        Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primaryContainer) {
                            Icon(
                                Icons.Default.Speed, contentDescription = null,
                                modifier = Modifier.padding(if (compact) SignalSpacing.Large else SignalSpacing.ExtraLarge)
                                    .size(if (compact) 40.dp else SignalSpacing.TouchTarget),
                                tint = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                        if (networkReady) {
                            Text(stringResource(R.string.measurement_ready), style = MaterialTheme.typography.titleMedium,
                                textAlign = TextAlign.Center)
                        }
                    }
                }
                MeasurementAction(stringResource(R.string.measurement_start), onStart)
            }
        }
        SpeedTestState.CheckingLocation, SpeedTestState.Running -> {
            MeasurementProgress(
                if (state == SpeedTestState.CheckingLocation) R.string.measurement_checking_location else R.string.measurement_running,
                onCancel
            )
        }
        is SpeedTestState.ConfirmLocal, is SpeedTestState.ConfirmMLabConsent -> MeasurementProgress(R.string.measurement_preparing)
        SpeedTestState.Saving -> MeasurementProgress(R.string.measurement_saving)
        is SpeedTestState.Success -> {
            SignalCard {
                val measurement = state.result
                val metadata = measurement.metadata
                val noData = stringResource(R.string.measurement_no_data)
                val transport = when (measurement.transport) {
                    NetworkTransport.WIFI -> stringResource(R.string.measurement_wifi)
                    NetworkTransport.CELLULAR -> stringResource(R.string.measurement_cellular)
                    else -> noData
                }

                Text(stringResource(R.string.measurement_result_title), style = MaterialTheme.typography.titleLarge)
                MeasurementMetrics(
                    measurement.speedTest.downloadMbps,
                    measurement.speedTest.uploadMbps,
                    measurement.speedTest.latencyMs,
                    locale,
                    emphasizeDownload = true
                )
                Column(verticalArrangement = Arrangement.spacedBy(SignalSpacing.Tiny)) {
                    Text(stringResource(R.string.measurement_network, transport), style = MaterialTheme.typography.bodyMedium)
                    val auditoriumLabel = measurement.auditoriumId?.let { auditoriumLabels[it] ?: it.toString() }
                    Text(
                        if (auditoriumLabel == null) stringResource(R.string.measurement_without_auditorium)
                        else stringResource(R.string.measurement_auditorium, auditoriumLabel),
                        style = MaterialTheme.typography.bodyMedium
                    )
                }

                val savedStatus = state.savedStatus
                if (savedStatus == null) {
                    SignalNotice(stringResource(R.string.measurement_save_unconfirmed), tone = SignalNoticeTone.ERROR)
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(SignalSpacing.Tiny)) {
                        Text(stringResource(R.string.measurement_saved_on_device), style = MaterialTheme.typography.bodyMedium)
                        MeasurementStatus(savedStatus, if (savedStatus == MeasurementSyncStatus.PENDING)
                            stringResource(R.string.measurement_awaiting_upload) else syncStatusText(savedStatus))
                    }
                }
                state.localOnlyReason?.let { Text(localOnlyReasonText(it)) }
                Column(verticalArrangement = Arrangement.spacedBy(SignalSpacing.Small)) {
                    MeasurementAction(stringResource(R.string.measurement_again), onStart)
                    NewMeasurementAction(onNewMeasurement)
                    onOpenStatistics?.let { open ->
                        TextButton(onClick = open, modifier = Modifier.fillMaxWidth().heightIn(min = SignalSpacing.TouchTarget)) {
                            Text(stringResource(R.string.measurement_open_statistics))
                        }
                    }
                }
                key(measurement.startedAt) {
                    var showDetails by rememberSaveable { mutableStateOf(false) }
                    TextButton(onClick = { showDetails = !showDetails }, modifier = Modifier.heightIn(min = SignalSpacing.TouchTarget)) {
                        Text(stringResource(if (showDetails) R.string.measurement_hide_details else R.string.measurement_show_details))
                    }
                    if (showDetails) {
                        Text(stringResource(R.string.measurement_bssid, metadata.bssid ?: noData))
                        val rssi = metadata.rssi?.let { stringResource(R.string.measurement_dbm, it) }
                        Text(stringResource(R.string.measurement_rssi, rssi ?: noData))
                        Text(stringResource(R.string.measurement_operator, metadata.operator ?: noData))
                        Text(stringResource(R.string.measurement_started_at, measurement.startedAt.toString()))
                    }
                }
            }
        }
        is SpeedTestState.Error -> {
            SignalCard {
                SignalNotice(state.message, tone = SignalNoticeTone.ERROR)
                MeasurementAction(stringResource(R.string.measurement_again), onStart)
                NewMeasurementAction(onNewMeasurement)
            }
        }
        is SpeedTestState.QuotaReached -> {
            val minutes = (state.retryAfter.toMillis() + 59_999) / 60_000
            val wait = if (minutes < 60) stringResource(R.string.measurement_quota_minutes, minutes)
                else stringResource(R.string.measurement_quota_hours_minutes, minutes / 60, minutes % 60)
            SignalCard {
                SignalNotice(stringResource(R.string.measurement_quota_reached, wait), tone = SignalNoticeTone.WARNING)
                MeasurementAction(stringResource(R.string.measurement_again), onStart)
                NewMeasurementAction(onNewMeasurement)
            }
        }
    }
}

@Composable
private fun NewMeasurementAction(onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().heightIn(min = SignalSpacing.TouchTarget)
    ) {
        Text(stringResource(R.string.measurement_new))
    }
}

@Composable
private fun MeasurementProgress(message: Int, onCancel: (() -> Unit)? = null) {
    SignalCard {
        Column(
            Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(SignalSpacing.Medium)
        ) {
            CircularProgressIndicator(Modifier.size(72.dp).testTag("measurement_progress"))
            Text(
                stringResource(message), Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center
            )
        }
        onCancel?.let { cancel ->
            OutlinedButton(onClick = cancel, modifier = Modifier.fillMaxWidth().heightIn(min = SignalSpacing.TouchTarget)) {
                Text(stringResource(R.string.measurement_cancel_confirmation))
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MeasurementHistoryRow(
    measurement: MeasurementEntity,
    locale: Locale,
    formatter: DateTimeFormatter,
    auditoriumLabel: String?,
    onRetry: () -> Unit
) {
    Surface(Modifier.fillMaxWidth().testTag("statistics_history_row_${measurement.id}"),
        shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.padding(SignalSpacing.Medium), verticalArrangement = Arrangement.spacedBy(SignalSpacing.Small)) {
            val transport = when (measurement.networkType) {
                "WIFI" -> stringResource(R.string.measurement_wifi)
                "MOBILE", "CELLULAR" -> stringResource(R.string.measurement_cellular)
                else -> measurement.networkType
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(SignalSpacing.Medium),
                verticalArrangement = Arrangement.spacedBy(SignalSpacing.Tiny)) {
                Text(
                    formatter.format(Instant.ofEpochMilli(measurement.createdAt)),
                    style = MaterialTheme.typography.titleMedium
                )
                Text(transport, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            measurement.auditoriumId?.let {
                Text(stringResource(R.string.measurement_auditorium, auditoriumLabel ?: it.toString()),
                    style = MaterialTheme.typography.bodyMedium)
            }
            val speedUnit = stringResource(R.string.measurement_mbps)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(SignalSpacing.Large),
                verticalArrangement = Arrangement.spacedBy(SignalSpacing.Small)) {
                HistoryMetric(R.string.measurement_download_label, measurement.downloadSpeed, speedUnit, locale)
                HistoryMetric(R.string.measurement_upload_label, measurement.uploadSpeed, speedUnit, locale)
                measurement.latencyMs?.takeIf(Double::isFinite)?.let { latency ->
                    HistoryMetric(R.string.measurement_latency_label, latency, stringResource(R.string.measurement_ms), locale)
                }
            }
            val eligiblePending = measurement.capturedByApp &&
                measurement.campusLocationStatus == CampusLocationStatus.INSIDE
            val status = if (!eligiblePending && measurement.syncStatus == MeasurementSyncStatus.PENDING) {
                stringResource(R.string.measurement_legacy_pending)
            } else {
                syncStatusText(measurement.syncStatus)
            }
            MeasurementStatus(
                if (!eligiblePending && measurement.syncStatus == MeasurementSyncStatus.PENDING)
                    MeasurementSyncStatus.LOCAL_ONLY else measurement.syncStatus,
                status
            )
            measurement.localOnlyReason?.let { Text(localOnlyReasonText(it)) }
            if (measurement.syncStatus == MeasurementSyncStatus.SYNCED &&
                measurement.serverMappingStatus == MeasurementMappingStatus.UNMAPPED
            ) {
                Text(stringResource(R.string.measurement_sent_unmapped))
            }
            if (measurement.syncStatus == MeasurementSyncStatus.FAILED) {
                measurement.syncFailure?.let { failure ->
                    Text(syncFailureText(failure), style = MaterialTheme.typography.bodySmall)
                    if (eligiblePending && failure.canRetryManually) {
                        TextButton(onClick = onRetry, modifier = Modifier.heightIn(min = SignalSpacing.TouchTarget)) {
                            Text(stringResource(R.string.measurement_retry_upload))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HistoryMetric(label: Int, value: Double, unit: String, locale: Locale) {
    Column(verticalArrangement = Arrangement.spacedBy(SignalSpacing.Tiny)) {
        Text(stringResource(label), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            if (value.isFinite()) "${formatMeasurementValue(value, locale)} $unit" else stringResource(R.string.measurement_no_data),
            style = MaterialTheme.typography.titleMedium
        )
    }
}

@Composable
private fun MeasurementAction(text: String, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        contentPadding = PaddingValues(horizontal = SignalSpacing.Large, vertical = SignalSpacing.Medium),
        modifier = Modifier.fillMaxWidth().heightIn(min = SignalSpacing.TouchTarget + SignalSpacing.Tiny)
    ) { Text(text) }
}

@Composable
internal fun MeasurementMetrics(
    download: Double, upload: Double, latency: Double?, locale: Locale, emphasizeDownload: Boolean = false
) {
    fun formatted(value: Double?) = value?.takeIf(Double::isFinite)?.let { formatMeasurementValue(it, locale) }
    val metrics = listOf(
        Metric(stringResource(if (emphasizeDownload) R.string.map_card_download else R.string.measurement_download_label), formatted(download), stringResource(R.string.measurement_mbps)),
        Metric(stringResource(if (emphasizeDownload) R.string.map_card_upload else R.string.measurement_upload_label), formatted(upload), stringResource(R.string.measurement_mbps)),
        Metric(stringResource(R.string.measurement_latency_label), formatted(latency), stringResource(R.string.measurement_ms))
    )
    val secondary = if (emphasizeDownload) metrics.drop(1) else metrics
    if (emphasizeDownload) {
        val primary = metrics.first()
        Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium,
            color = MaterialTheme.colorScheme.primaryContainer, contentColor = MaterialTheme.colorScheme.onPrimaryContainer) {
            Column(Modifier.padding(SignalSpacing.Medium), verticalArrangement = Arrangement.spacedBy(SignalSpacing.Tiny)) {
                Text(primary.label, style = MaterialTheme.typography.labelLarge)
                Text(primary.value ?: stringResource(R.string.measurement_no_data), style = MaterialTheme.typography.displaySmall)
                if (primary.value != null) Text(primary.unit, style = MaterialTheme.typography.labelMedium)
            }
        }
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if (maxWidth >= 280.dp && LocalDensity.current.fontScale <= 1.25f) {
            Row(horizontalArrangement = Arrangement.spacedBy(SignalSpacing.Small)) {
                secondary.forEach { MetricTile(it, Modifier.weight(1f)) }
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(SignalSpacing.Small)) {
                secondary.forEach { MetricTile(it, Modifier.fillMaxWidth()) }
            }
        }
    }
}

private data class Metric(val label: String, val value: String?, val unit: String)

@Composable
private fun MetricTile(metric: Metric, modifier: Modifier) {
    Surface(modifier, shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.padding(SignalSpacing.Small), verticalArrangement = Arrangement.spacedBy(SignalSpacing.Tiny)) {
            Text(metric.label, style = MaterialTheme.typography.labelMedium, color = LocalSignalColors.current.mutedOnTint)
            Text(
                metric.value ?: stringResource(R.string.measurement_no_data),
                style = if (metric.value == null) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.titleLarge
            )
            if (metric.value != null) {
                Text(metric.unit, style = MaterialTheme.typography.labelMedium, color = LocalSignalColors.current.mutedOnTint)
            }
        }
    }
}

@Composable
private fun MeasurementStatus(status: MeasurementSyncStatus, text: String) {
    val colors = MaterialTheme.colorScheme
    val semanticColors = LocalSignalColors.current
    val (background, content) = when (status) {
        MeasurementSyncStatus.LOCAL_ONLY -> colors.secondaryContainer to colors.onSecondaryContainer
        MeasurementSyncStatus.PENDING -> semanticColors.pending.background to semanticColors.pending.content
        MeasurementSyncStatus.SYNCED -> semanticColors.synced.background to semanticColors.synced.content
        MeasurementSyncStatus.FAILED -> colors.errorContainer to colors.onErrorContainer
    }
    Surface(shape = MaterialTheme.shapes.small, color = background, contentColor = content) {
        Text(text, Modifier.padding(horizontal = SignalSpacing.Small, vertical = SignalSpacing.Tiny),
            style = MaterialTheme.typography.labelLarge)
    }
}

@Preview
@Preview(uiMode = android.content.res.Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun MeasurementMetricsPreview() {
    LiveSignalMapTheme {
        SignalCard {
            MeasurementMetrics(126.48, 34.18, 19.5, Locale.forLanguageTag("ru-RU"))
            MeasurementStatus(MeasurementSyncStatus.SYNCED, syncStatusText(MeasurementSyncStatus.SYNCED))
        }
    }
}

@Composable
private fun syncStatusText(status: MeasurementSyncStatus): String = stringResource(
    when (status) {
        MeasurementSyncStatus.LOCAL_ONLY -> R.string.measurement_status_local
        MeasurementSyncStatus.PENDING -> R.string.measurement_status_pending
        MeasurementSyncStatus.SYNCED -> R.string.measurement_status_synced
        MeasurementSyncStatus.FAILED -> R.string.measurement_status_failed
    }
)

@Composable
private fun syncFailureText(failure: MeasurementSyncFailure): String = stringResource(
    when (failure) {
        MeasurementSyncFailure.INVALID_MEASUREMENT -> R.string.measurement_sync_invalid
        MeasurementSyncFailure.INVALID_INSTALLATION_ID -> R.string.measurement_sync_invalid_installation
        MeasurementSyncFailure.ID_CONFLICT -> R.string.measurement_sync_conflict
        MeasurementSyncFailure.AUDITORIUM_NOT_FOUND -> R.string.measurement_sync_auditorium
        MeasurementSyncFailure.AUTHORIZATION -> R.string.measurement_sync_authorization
        MeasurementSyncFailure.ENDPOINT_UNAVAILABLE -> R.string.measurement_sync_endpoint
        MeasurementSyncFailure.NON_RETRYABLE_HTTP -> R.string.measurement_sync_rejected
        MeasurementSyncFailure.RATE_LIMITED -> R.string.measurement_sync_rate_limited
        MeasurementSyncFailure.TEMPORARY_SERVER_ERROR,
        MeasurementSyncFailure.SERVER_ERROR -> R.string.measurement_sync_server
        MeasurementSyncFailure.NETWORK_ERROR -> R.string.measurement_sync_network
        MeasurementSyncFailure.INVALID_RECEIPT,
        MeasurementSyncFailure.UNCONFIRMED -> R.string.measurement_sync_unconfirmed
    }
)

@Composable
private fun localOnlyReasonText(reason: LocalOnlyReason): String = stringResource(
    when (reason) {
        LocalOnlyReason.OUTSIDE_CAMPUS -> R.string.measurement_outside_title
        LocalOnlyReason.LOCATION_PERMISSION -> R.string.measurement_location_permission
        LocalOnlyReason.LOCATION_DISABLED -> R.string.measurement_location_disabled
        LocalOnlyReason.LOCATION_UNAVAILABLE -> R.string.measurement_location_unavailable
        LocalOnlyReason.LOCATION_TIMEOUT -> R.string.measurement_location_timeout
        LocalOnlyReason.LOCATION_STALE -> R.string.measurement_location_stale
        LocalOnlyReason.LOCATION_ACCURACY -> R.string.measurement_location_accuracy
        LocalOnlyReason.LOCATION_PROVIDER_UNAVAILABLE -> R.string.measurement_location_provider_unavailable
        LocalOnlyReason.LOCATION_NO_COORDINATES -> R.string.measurement_location_no_coordinates
        LocalOnlyReason.LOCATION_NEAR_BOUNDARY -> R.string.measurement_location_near_boundary
        LocalOnlyReason.LOCATION_CONFLICT -> R.string.measurement_location_conflict
        LocalOnlyReason.NETWORK_METADATA -> R.string.measurement_network_metadata_missing
        LocalOnlyReason.INVALID_SPEEDS -> R.string.measurement_invalid_speeds
        LocalOnlyReason.DEMO_MODE -> R.string.measurement_demo_local
    }
)
internal fun formatMeasurementValue(value: Double, locale: Locale): String =
    String.format(locale, "%.2f", value)

internal fun formatMeasurementLatency(value: Double?, locale: Locale): String =
    value?.let { "${formatMeasurementValue(it, locale)} мс" } ?: "Нет данных"
