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

    private data class StatisticsSnapshot(
        val numBytes: Long,
        val elapsedTimeMicros: Long
    )

    private var appSnapshot: StatisticsSnapshot? = null
    private var tcpSnapshot: StatisticsSnapshot? = null
    private var latencyMs: Double? = null

    fun recordMeasurement(measurement: Ndt7Measurement) {
        recordLatency(measurement)

        appSnapshot = updateSnapshot(
            current = appSnapshot,
            numBytes = measurement.appInfo?.numBytes,
            elapsedTimeMicros =
                measurement.appInfo?.elapsedTimeMicros
        )

        tcpSnapshot = updateSnapshot(
            current = tcpSnapshot,
            numBytes = measurement.tcpInfo?.bytesReceived,
            elapsedTimeMicros =
                measurement.tcpInfo?.elapsedTimeMicros
        )
    }

    private fun recordLatency(
        measurement: Ndt7Measurement
    ) {
        val newLatency =
            metricsCalculator.calculateLatencyFromMicros(
                measurement.tcpInfo?.minRttMicros
            ) ?: return

        latencyMs = latencyMs?.let {
            minOf(it, newLatency)
        } ?: newLatency
    }

    private fun updateSnapshot(
        current: StatisticsSnapshot?,
        numBytes: Long?,
        elapsedTimeMicros: Long?
    ): StatisticsSnapshot? {

        if (numBytes == null || elapsedTimeMicros == null) {
            return current
        }

        if (numBytes < 0 || elapsedTimeMicros <= 0) {
            return current
        }

        if (current != null) {
            if (numBytes < current.numBytes ||
                elapsedTimeMicros < current.elapsedTimeMicros
            ) {
                return current
            }
        }

        return StatisticsSnapshot(
            numBytes = numBytes,
            elapsedTimeMicros = elapsedTimeMicros
        )
    }

    fun buildResult(): Ndt7UploadResult {

        val snapshot = appSnapshot
            ?.takeIf { it.numBytes > 0 }
            ?: tcpSnapshot?.takeIf { it.numBytes > 0 }
            ?: throw IOException(
                "No upload data received by server"
            )

        val uploadMbps =
            metricsCalculator.calculateSpeedMbps(
                numBytes = snapshot.numBytes,
                elapsedTimeMicros = snapshot.elapsedTimeMicros
            ) ?: throw IOException(
                "Invalid upload measurement duration"
            )

        return Ndt7UploadResult(
            uploadMbps = uploadMbps,
            latencyMs = latencyMs,
            receivedBytes = snapshot.numBytes,
            elapsedTimeMicros = snapshot.elapsedTimeMicros
        )
    }
}