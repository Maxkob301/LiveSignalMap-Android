
package com.livesignalmap.mobile.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.livesignalmap.mobile.R
import com.livesignalmap.mobile.data.local.entity.MeasurementEntity
import com.livesignalmap.mobile.domain.model.MeasurementMappingStatus
import com.livesignalmap.mobile.domain.model.MeasurementSyncFailure
import com.livesignalmap.mobile.domain.model.MeasurementSyncStatus
import com.livesignalmap.mobile.domain.model.CampusLocationStatus
import com.livesignalmap.mobile.domain.model.LocalOnlyReason
import com.livesignalmap.mobile.domain.model.NetworkTransport
import com.livesignalmap.mobile.ui.measurement.MeasurementViewModel
import com.livesignalmap.mobile.ui.measurement.SpeedTestState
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
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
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

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "Измерение скорости",
                    style = MaterialTheme.typography.headlineMedium
                )
                if (auditorium != null) {
                    val label = auditorium.label ?: stringResource(R.string.measurement_unnamed_room)
                    Text(stringResource(R.string.measurement_selected_auditorium, label))
                    TextButton(onClick = onClearAuditorium, enabled = !waitingForPermission) {
                        Text(stringResource(R.string.measurement_clear_auditorium))
                    }
                } else {
                    Text(stringResource(R.string.measurement_without_auditorium))
                }
                directoryNotice?.let { AuditoriumDirectoryMessage(it, onRetryDirectory) }
                MeasurementControls(
                    state = speedTestState,
                    locale = locale,
                    auditoriumLabels = auditoriumLabels,
                    canStart = !waitingForPermission,
                    onStart = startMeasurement,
                    onCancel = viewModel::cancelMeasurement
                )
            }
        }
        item {
            Text(
                text = stringResource(R.string.measurement_history),
                style = MaterialTheme.typography.titleLarge
            )
            if (retryScheduleFailed) Text(stringResource(R.string.measurement_retry_schedule_failed))
            when {
                historyUnavailable -> Text(stringResource(R.string.measurement_history_unavailable))
                measurements.isEmpty() -> Text(stringResource(R.string.measurement_history_empty))
            }
        }
        items(measurements, key = { it.id }) { measurement ->
            MeasurementHistoryRow(
                measurement,
                locale,
                dateTimeFormatter,
                measurement.auditoriumId?.let(auditoriumLabels::get),
                onRetry = { viewModel.retryMeasurementSync(measurement) }
            )
        }
    }
}

@Composable
private fun MeasurementControls(
    state: SpeedTestState,
    locale: Locale,
    auditoriumLabels: Map<Long, String>,
    canStart: Boolean,
    onStart: () -> Unit,
    onCancel: () -> Unit
) {
    when (state) {
        SpeedTestState.Idle -> {
            Button(onClick = onStart, enabled = canStart) {
                Text("Начать измерение")
            }
        }
        SpeedTestState.CheckingLocation, SpeedTestState.Running -> {
            CircularProgressIndicator()
            Text(
                if (state == SpeedTestState.CheckingLocation) {
                    stringResource(R.string.measurement_checking_location)
                } else {
                    "Выполняется измерение..."
                }
            )
            OutlinedButton(onClick = onCancel) {
                Text("Отменить")
            }
        }
        is SpeedTestState.ConfirmLocal -> Unit
        SpeedTestState.Saving -> {
            CircularProgressIndicator()
            Text(stringResource(R.string.measurement_saving))
        }
        is SpeedTestState.Success -> {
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
                Text(
                    text = stringResource(R.string.measurement_save_unconfirmed),
                    color = MaterialTheme.colorScheme.error
                )
            } else {
                Text(stringResource(R.string.measurement_saved, syncStatusText(savedStatus)))
            }
            state.localOnlyReason?.let { Text(localOnlyReasonText(it)) }
            Button(onClick = onStart, enabled = canStart) {
                Text("Повторить измерение")
            }
        }
        is SpeedTestState.Error -> {
            Text(text = state.message, color = MaterialTheme.colorScheme.error)
            Button(onClick = onStart, enabled = canStart) {
                Text("Повторить измерение")
            }
        }
    }
}

@Composable
private fun MeasurementHistoryRow(
    measurement: MeasurementEntity,
    locale: Locale,
    formatter: DateTimeFormatter,
    auditoriumLabel: String?,
    onRetry: () -> Unit
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            val transport = when (measurement.networkType) {
                "WIFI" -> stringResource(R.string.measurement_wifi)
                "MOBILE", "CELLULAR" -> stringResource(R.string.measurement_cellular)
                else -> measurement.networkType
            }
            Text(transport, style = MaterialTheme.typography.titleMedium)
            MeasurementMetrics(
                measurement.downloadSpeed,
                measurement.uploadSpeed,
                measurement.latencyMs,
                locale
            )
            Text(formatter.format(Instant.ofEpochMilli(measurement.createdAt)))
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
            Text(status)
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
}

@Composable
private fun MeasurementMetrics(download: Double, upload: Double, latency: Double?, locale: Locale) {
    Text(stringResource(R.string.measurement_download, formatMeasurementValue(download, locale)))
    Text(stringResource(R.string.measurement_upload, formatMeasurementValue(upload, locale)))
    Text(stringResource(R.string.measurement_latency, formatMeasurementLatency(latency, locale)))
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
