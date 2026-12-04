
package com.livesignalmap.mobile.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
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
import com.livesignalmap.mobile.domain.model.NetworkTransport
import com.livesignalmap.mobile.ui.measurement.MeasurementViewModel
import com.livesignalmap.mobile.ui.measurement.SpeedTestState
import java.util.Locale

@Composable
fun MeasurementScreen(
    viewModel: MeasurementViewModel,
    modifier: Modifier = Modifier,
    auditoriumId: Long? = null
) {
    val measurements by viewModel.measurements
        .collectAsStateWithLifecycle()

    val speedTestState by viewModel.speedTestState
        .collectAsStateWithLifecycle()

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
            if (!locationRequested &&
                context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) !=
                PackageManager.PERMISSION_GRANTED &&
                viewModel.canRequestWifiMetadataPermission()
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

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(
            16.dp,
            Alignment.CenterVertically
        )
    ) {
        Text(
            text = "Измерение скорости",
            style = MaterialTheme.typography.headlineMedium
        )

        when (val state = speedTestState) {

            SpeedTestState.Idle -> {
                Button(
                    onClick = startMeasurement,
                    enabled = !waitingForPermission
                ) {
                    Text("Начать измерение")
                }
            }

            SpeedTestState.Running -> {
                CircularProgressIndicator()

                Text("Выполняется измерение...")

                OutlinedButton(
                    onClick = viewModel::cancelMeasurement
                ) {
                    Text("Отменить")
                }
            }

            is SpeedTestState.Success -> {
                val locale = LocalConfiguration.current.locales[0] ?: Locale.ROOT
                val measurement = state.result
                val speedTest = measurement.speedTest
                val metadata = measurement.metadata
                val noData = stringResource(R.string.measurement_no_data)
                val transport = when (measurement.transport) {
                    NetworkTransport.WIFI -> stringResource(R.string.measurement_wifi)
                    NetworkTransport.CELLULAR -> stringResource(R.string.measurement_cellular)
                    else -> noData
                }

                Text(
                    text = "Загрузка: ${formatMeasurementValue(speedTest.downloadMbps, locale)} Мбит/с"
                )

                Text(
                    text = "Отдача: ${formatMeasurementValue(speedTest.uploadMbps, locale)} Мбит/с"
                )

                Text(
                    text = "Задержка: ${formatMeasurementLatency(speedTest.latencyMs, locale)}"
                )

                Text(stringResource(R.string.measurement_network, transport))
                Text(stringResource(R.string.measurement_bssid, metadata.bssid ?: noData))
                val rssi = metadata.rssi?.let { stringResource(R.string.measurement_dbm, it) }
                Text(stringResource(R.string.measurement_rssi, rssi ?: noData))
                Text(stringResource(R.string.measurement_operator, metadata.operator ?: noData))
                Text(stringResource(R.string.measurement_auditorium, measurement.auditoriumId ?: noData))
                Text(stringResource(R.string.measurement_started_at, measurement.startedAt.toString()))

                Button(
                    onClick = startMeasurement,
                    enabled = !waitingForPermission
                ) {
                    Text("Повторить измерение")
                }
            }

            is SpeedTestState.Error -> {
                Text(
                    text = state.message,
                    color = MaterialTheme.colorScheme.error
                )

                Button(
                    onClick = startMeasurement,
                    enabled = !waitingForPermission
                ) {
                    Text("Повторить измерение")
                }
            }
        }

        Text(
            text = if (measurements.isEmpty()) {
                "История измерений пока пуста"
            } else {
                "Сохранено измерений: ${measurements.size}"
            },
            style = MaterialTheme.typography.bodyMedium
        )
    }
}

internal fun formatMeasurementValue(value: Double, locale: Locale): String =
    String.format(locale, "%.2f", value)

internal fun formatMeasurementLatency(value: Double?, locale: Locale): String =
    value?.let { "${formatMeasurementValue(it, locale)} мс" } ?: "Нет данных"
