package com.livesignalmap.mobile.data.speedtest.ndt7.metrics

import com.livesignalmap.mobile.data.speedtest.ndt7.model.Ndt7AppInfo
import com.livesignalmap.mobile.data.speedtest.ndt7.model.Ndt7TcpInfo

internal object Ndt7MetricsCalculator : MetricsCalculator {

    override fun calculateSpeedMbps(
        numBytes: Long,
        elapsedTimeMicros: Long
    ): Double? {
        if (numBytes < 0 || elapsedTimeMicros <= 0) {
            return null
        }

        return numBytes.toDouble() * 8.0 /
                elapsedTimeMicros.toDouble()
    }

    fun calculateSpeedMbps(
        appInfo: Ndt7AppInfo?
    ): Double? {
        val numBytes = appInfo?.numBytes ?: return null
        val elapsedTimeMicros =
            appInfo.elapsedTimeMicros ?: return null

        return calculateSpeedMbps(
            numBytes,
            elapsedTimeMicros
        )
    }

    override fun calculateLatencyFromMicros(
        minRttMicros: Long?
    ): Double? {
        if (minRttMicros == null || minRttMicros <= 0) {
            return null
        }

        return minRttMicros.toDouble() / 1000.0
    }

    fun calculateLatencyMs(
        tcpInfo: Ndt7TcpInfo?
    ): Double? {
        return calculateLatencyFromMicros(tcpInfo?.minRttMicros)
    }
}