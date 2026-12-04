
package com.livesignalmap.mobile.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.AlertDialog
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.SignalCellularAlt
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.tooling.preview.Preview
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.livesignalmap.mobile.R
import com.livesignalmap.mobile.data.local.entity.MeasurementEntity
import com.livesignalmap.mobile.domain.model.MeasurementMappingStatus
import com.livesignalmap.mobile.domain.model.MeasurementSyncFailure
import com.livesignalmap.mobile.domain.model.MeasurementSyncStatus
import com.livesignalmap.mobile.domain.model.CampusLocationStatus
import com.livesignalmap.mobile.domain.model.LocalOnlyReason
import com.livesignalmap.mobile.domain.model.NetworkTransport
import com.livesignalmap.mobile.domain.model.NetworkState
import com.livesignalmap.mobile.ui.components.ScreenHeading
import com.livesignalmap.mobile.ui.components.SignalCard
import com.livesignalmap.mobile.ui.components.SignalLoading
import com.livesignalmap.mobile.ui.components.SignalNotice
import com.livesignalmap.mobile.ui.measurement.MeasurementViewModel
import com.livesignalmap.mobile.ui.measurement.SpeedTestState
import com.livesignalmap.mobile.ui.theme.LiveSignalMapTheme
import com.livesignalmap.mobile.ui.theme.LocalSignalColors
import com.livesignalmap.mobile.ui.theme.SignalSpacing
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

@Composable
internal fun MeasurementScreen(
    viewModel: MeasurementViewModel,
    modifier: Modifier = Modifier,
    auditorium: AuditoriumSelection?,
    networkState: NetworkState,
    auditoriumLabels: Map<Long, String>,
    directoryNotice: AuditoriumDirectoryNotice?,
    onRetryDirectory: () -> Unit,
    onClearAuditorium: () -> Unit
) {
    val measurements by viewModel.measurements
        .collectAsStateWithLifecycle()

    val speedTestState by viewModel.speedTestState
        .collectAsStateWithLifecycle()

    val historyUnavailable by viewModel.historyUnavailable.collectAsStateWithLifecycle()
    val retryScheduleFailed by viewModel.retryScheduleFailed.collectAsStateWithLifecycle()
    val locale = LocalConfiguration.current.locales[0] ?: Locale.ROOT
    val zone = ZoneId.systemDefault()
    val dateTimeFormatter = remember(locale, zone) {
        DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT)
            .withLocale(locale)
            .withZone(zone)
    }

    val context = LocalContext.current
    var locationRequested by rememberSaveable { mutableStateOf(false) }
    var waitingForPermission by rememberSaveable { mutableStateOf(false) }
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
                Column(verticalArrangement = Arrangement.spacedBy(SignalSpacing.Small)) {
                    if (!outside) pending.check.reason?.let { Text(localOnlyReasonText(it)) }
                    Text(stringResource(R.string.measurement_local_dialog_message))
                }
            },
            confirmButton = {
                TextButton(onClick = viewModel::confirmLocalMeasurement) {
                    Text(stringResource(R.string.measurement_continue))
                }
            },
            dismissButton = {
                TextButton(onClick = viewModel::cancelMeasurement) {
                    Text(stringResource(R.string.measurement_cancel_confirmation))
                }
            }
        )
    }

    Box(modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier.widthIn(max = SignalSpacing.ContentWidth).fillMaxSize().testTag("measurement_list"),
            contentPadding = PaddingValues(SignalSpacing.Large),
            verticalArrangement = Arrangement.spacedBy(SignalSpacing.Large)
        ) {
            item {
                ScreenHeading(stringResource(R.string.measurement_heading))
            }
            item {
                SignalCard {
                    MeasurementConnection(networkState.transport)
                    HorizontalDivider()
                    val label = auditorium?.label ?: stringResource(R.string.measurement_unnamed_room)
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(SignalSpacing.Small)
                    ) {
                        Icon(
                            Icons.Default.LocationOn, contentDescription = null,
                            modifier = Modifier.size(SignalSpacing.Icon),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            if (auditorium == null) stringResource(R.string.measurement_without_auditorium)
                            else stringResource(R.string.measurement_selected_auditorium, label),
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                    if (auditorium != null) {
                        TextButton(onClick = onClearAuditorium, enabled = !waitingForPermission) {
                            Text(stringResource(R.string.measurement_clear_auditorium))
                        }
                    }
                    directoryNotice?.let { AuditoriumDirectoryMessage(it, onRetryDirectory) }
                }
            }
            item {
                MeasurementControls(speedTestState, locale, auditoriumLabels, !waitingForPermission,
                    startMeasurement, viewModel::cancelMeasurement)
            }
            item {
                ScreenHeading(stringResource(R.string.measurement_history))
            }
            if (retryScheduleFailed) {
                item { SignalNotice(stringResource(R.string.measurement_retry_schedule_failed), isError = true) }
            }
            if (historyUnavailable || measurements.isEmpty()) {
                item {
                    SignalNotice(
                        stringResource(if (historyUnavailable) R.string.measurement_history_unavailable
                            else R.string.measurement_history_empty),
                        isError = historyUnavailable
                    )
                }
            }
            items(measurements, key = { it.id }) { measurement ->
                MeasurementHistoryRow(
                    measurement, locale, dateTimeFormatter,
                    measurement.auditoriumId?.let(auditoriumLabels::get),
                    onRetry = { viewModel.retryMeasurementSync(measurement) }
                )
            }
        }
    }
}

@Composable
private fun MeasurementConnection(transport: NetworkTransport) {
    val label = when (transport) {
        NetworkTransport.WIFI -> R.string.measurement_wifi
        NetworkTransport.CELLULAR -> R.string.measurement_cellular
        NetworkTransport.NONE -> R.string.measurement_disconnected
        else -> R.string.measurement_no_data
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(SignalSpacing.Medium)) {
        Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.primaryContainer) {
            Icon(
                if (transport == NetworkTransport.WIFI) Icons.Default.Wifi else Icons.Default.SignalCellularAlt,
                contentDescription = null,
                modifier = Modifier.padding(SignalSpacing.Medium).size(SignalSpacing.Icon)
            )
        }
        Column {
            Text(stringResource(R.string.measurement_connection), style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(stringResource(label), style = MaterialTheme.typography.titleMedium)
        }
    }
}

@Composable
internal fun MeasurementControls(
    state: SpeedTestState,
    locale: Locale,
    auditoriumLabels: Map<Long, String>,
    canStart: Boolean,
    onStart: () -> Unit,
    onCancel: () -> Unit
) {
    when (state) {
        SpeedTestState.Idle -> {
            MeasurementAction(stringResource(R.string.measurement_start), canStart, onStart)
        }
        SpeedTestState.CheckingLocation, SpeedTestState.Running -> {
            SignalCard {
                SignalLoading(stringResource(if (state == SpeedTestState.CheckingLocation)
                    R.string.measurement_checking_location else R.string.measurement_running))
                OutlinedButton(onClick = onCancel, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.measurement_cancel_confirmation))
                }
            }
        }
        is SpeedTestState.ConfirmLocal -> Unit
        SpeedTestState.Saving -> {
            SignalCard { SignalLoading(stringResource(R.string.measurement_saving)) }
        }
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

                MeasurementMetrics(
                    measurement.speedTest.downloadMbps,
                    measurement.speedTest.uploadMbps,
                    measurement.speedTest.latencyMs,
                    locale
                )
                Text(stringResource(R.string.measurement_network, transport))
                Text(stringResource(R.string.measurement_bssid, metadata.bssid ?: noData))
                val rssi = metadata.rssi?.let { stringResource(R.string.measurement_dbm, it) }
                Text(stringResource(R.string.measurement_rssi, rssi ?: noData))
                Text(stringResource(R.string.measurement_operator, metadata.operator ?: noData))
                val auditoriumLabel = measurement.auditoriumId?.let { auditoriumLabels[it] ?: it.toString() }
                Text(stringResource(R.string.measurement_auditorium, auditoriumLabel ?: noData))
                Text(stringResource(R.string.measurement_started_at, measurement.startedAt.toString()))

                val savedStatus = state.savedStatus
                if (savedStatus == null) {
                    SignalNotice(stringResource(R.string.measurement_save_unconfirmed), isError = true)
                } else {
                    MeasurementStatus(savedStatus, stringResource(R.string.measurement_saved, syncStatusText(savedStatus)))
                }
                state.localOnlyReason?.let { Text(localOnlyReasonText(it)) }
                MeasurementAction(stringResource(R.string.measurement_again), canStart, onStart)
            }
        }
        is SpeedTestState.Error -> {
            SignalCard {
                SignalNotice(state.message, isError = true)
                MeasurementAction(stringResource(R.string.measurement_again), canStart, onStart)
            }
        }
    }
}

@Composable
internal fun MeasurementHistoryRow(
    measurement: MeasurementEntity,
    locale: Locale,
    formatter: DateTimeFormatter,
    auditoriumLabel: String?,
    onRetry: () -> Unit
) {
    SignalCard {
        val transport = when (measurement.networkType) {
            "WIFI" -> stringResource(R.string.measurement_wifi)
            "MOBILE", "CELLULAR" -> stringResource(R.string.measurement_cellular)
            else -> measurement.networkType
        }
        Column(verticalArrangement = Arrangement.spacedBy(SignalSpacing.Tiny)) {
            Text(transport, style = MaterialTheme.typography.titleMedium)
            Text(
                formatter.format(Instant.ofEpochMilli(measurement.createdAt)),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        MeasurementMetrics(
            measurement.downloadSpeed,
            measurement.uploadSpeed,
            measurement.latencyMs,
            locale
        )
        measurement.auditoriumId?.let {
            Text(stringResource(R.string.measurement_auditorium, auditoriumLabel ?: it.toString()))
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
                Text(syncFailureText(failure))
                if (eligiblePending && failure.canRetryManually) {
                    TextButton(onClick = onRetry) {
                        Text(stringResource(R.string.measurement_retry_upload))
                    }
                }
            }
        }
    }
}

@Composable
private fun MeasurementAction(text: String, enabled: Boolean, onClick: () -> Unit) {
    Button(
        onClick = onClick, enabled = enabled,
        modifier = Modifier.fillMaxWidth().heightIn(min = SignalSpacing.TouchTarget)
    ) { Text(text) }
}

@Composable
internal fun MeasurementMetrics(download: Double, upload: Double, latency: Double?, locale: Locale) {
    val metrics = listOf(
        Metric(stringResource(R.string.measurement_download_label), formatMeasurementValue(download, locale), stringResource(R.string.measurement_mbps)),
        Metric(stringResource(R.string.measurement_upload_label), formatMeasurementValue(upload, locale), stringResource(R.string.measurement_mbps)),
        Metric(stringResource(R.string.measurement_latency_label), latency?.let { formatMeasurementValue(it, locale) }, stringResource(R.string.measurement_ms))
    )
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if (maxWidth >= 280.dp && LocalDensity.current.fontScale <= 1.25f) {
            Row(horizontalArrangement = Arrangement.spacedBy(SignalSpacing.Small)) {
                metrics.forEach { MetricTile(it, Modifier.weight(1f)) }
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(SignalSpacing.Small)) {
                metrics.forEach { MetricTile(it, Modifier.fillMaxWidth()) }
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
        LocalOnlyReason.NETWORK_METADATA -> R.string.measurement_network_metadata_missing
        LocalOnlyReason.INVALID_SPEEDS -> R.string.measurement_invalid_speeds
    }
)
internal fun formatMeasurementValue(value: Double, locale: Locale): String =
    String.format(locale, "%.2f", value)

internal fun formatMeasurementLatency(value: Double?, locale: Locale): String =
    value?.let { "${formatMeasurementValue(it, locale)} мс" } ?: "Нет данных"
