package com.livesignalmap.mobile.data.speedtest.ndt7.upload

import com.livesignalmap.mobile.data.speedtest.ndt7.metrics.MetricsCalculator
import com.livesignalmap.mobile.data.speedtest.ndt7.metrics.Ndt7MetricsCalculator
import com.livesignalmap.mobile.data.speedtest.ndt7.model.Ndt7Measurement
import com.livesignalmap.mobile.data.speedtest.ndt7.model.Ndt7UploadResult
import java.io.IOException

internal class Ndt7UploadAccumulator(
    private val metricsCalculator: MetricsCalculator =
        Ndt7MetricsCalculator
) {
    private var receivedBytes = 0L
    private var elapsedTimeMicros = 0L
    private var latencyMs: Double? = null

    fun recordMeasurement(measurement: Ndt7Measurement) {
        recordAppInfo(measurement)
        recordLatency(measurement)
    }

    private fun recordAppInfo(measurement: Ndt7Measurement) {
        val appInfo = measurement.appInfo ?: return

        val numBytes = appInfo.numBytes ?: return
        val elapsedTime = appInfo.elapsedTimeMicros ?: return

        if (numBytes < 0 || elapsedTime <= 0) return

        if (elapsedTime < elapsedTimeMicros) return
        if (numBytes < receivedBytes) return

        receivedBytes = numBytes
        elapsedTimeMicros = elapsedTime
    }

    private fun recordLatency(measurement: Ndt7Measurement) {
        val newLatency =
            metricsCalculator.calculateLatencyFromMicros(
                measurement.tcpInfo?.minRttMicros
            ) ?: return

        val currentLatency = latencyMs

        latencyMs = if (currentLatency == null) {
            newLatency
        } else {
            minOf(currentLatency, newLatency)
        }
    }

    fun buildResult(): Ndt7UploadResult {
        if (receivedBytes == 0L) {
            throw IOException(
                "No upload data received by server"
            )
        }

        val uploadMbps =
            metricsCalculator.calculateSpeedMbps(
                receivedBytes,
                elapsedTimeMicros
            ) ?: throw IOException(
                "Invalid upload measurement duration"
            )

        return Ndt7UploadResult(
            uploadMbps = uploadMbps,
            latencyMs = latencyMs,
            receivedBytes = receivedBytes,
            elapsedTimeMicros = elapsedTimeMicros
        )
    }
}