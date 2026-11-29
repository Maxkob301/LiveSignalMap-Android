package com.livesignalmap.mobile.data.speedtest.ndt7.metrics

internal interface MetricsCalculator {

    fun calculateSpeedMbps(
        numBytes: Long,
        elapsedTimeMicros: Long
    ): Double?

    fun calculateLatencyFromMicros(
        minRttMicros: Long?
    ): Double?
}