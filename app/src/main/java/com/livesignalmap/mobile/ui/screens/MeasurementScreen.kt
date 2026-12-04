
package com.livesignalmap.mobile.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.livesignalmap.mobile.ui.measurement.MeasurementViewModel
import com.livesignalmap.mobile.ui.measurement.SpeedTestState
import java.util.Locale

@Composable
fun MeasurementScreen(
    viewModel: MeasurementViewModel,
    modifier: Modifier = Modifier
) {
    val measurements by viewModel.measurements
        .collectAsStateWithLifecycle()

    val speedTestState by viewModel.speedTestState
        .collectAsStateWithLifecycle()

    Column(
        modifier = modifier
            .fillMaxSize()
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
                    onClick = viewModel::startMeasurement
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
                val locale = LocalConfiguration.current.locales[0]
                    ?: Locale.getDefault(Locale.Category.FORMAT)

                Text(
                    text = "Загрузка: ${formatMeasurementValue(state.result.downloadMbps, locale)} Мбит/с"
                )

                Text(
                    text = "Отдача: ${formatMeasurementValue(state.result.uploadMbps, locale)} Мбит/с"
                )

                Text(
                    text = "Задержка: ${formatMeasurementLatency(state.result.latencyMs, locale)}"
                )

                Button(
                    onClick = viewModel::startMeasurement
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
                    onClick = viewModel::startMeasurement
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
