package com.livesignalmap.mobile.data.speedtest.ndt7.download

import com.livesignalmap.mobile.data.speedtest.ndt7.MonotonicClock
import com.livesignalmap.mobile.data.speedtest.ndt7.metrics.MetricsCalculator
import com.livesignalmap.mobile.data.speedtest.ndt7.metrics.Ndt7MetricsCalculator
import com.livesignalmap.mobile.data.speedtest.ndt7.model.Ndt7DownloadResult
import com.livesignalmap.mobile.data.speedtest.ndt7.model.Ndt7Measurement
import java.io.IOException

internal class Ndt7DownloadAccumulator(
    private val clock: MonotonicClock,
    private val metricsCalculator: MetricsCalculator =
        Ndt7MetricsCalculator
) {
    private val startedAtNanos = clock.nowNanos()
    private var receivedBytes = 0L
    private var latencyMs: Double? = null

    fun recordBytes(byteCount: Int) {
        require(byteCount >= 0) {
            "Byte count must not be negative"
        }

        receivedBytes += byteCount.toLong()
    }

    fun recordMeasurement(measurement: Ndt7Measurement) {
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

    fun buildResult(): Ndt7DownloadResult {
        val elapsedTimeMicros =
            (clock.nowNanos() - startedAtNanos) / 1000L

        if (receivedBytes == 0L) {
            throw IOException("No download data received")
        }

        val downloadMbps =
            metricsCalculator.calculateSpeedMbps(
                receivedBytes,
                elapsedTimeMicros
            ) ?: throw IOException(
                "Invalid download measurement duration"
            )

        return Ndt7DownloadResult(
            downloadMbps = downloadMbps,
            latencyMs = latencyMs,
            receivedBytes = receivedBytes,
            elapsedTimeMicros = elapsedTimeMicros
        )
    }
}