package com.livesignalmap.mobile.data.speedtest.ndt7.model

internal data class Ndt7DownloadResult(
    val downloadMbps: Double,
    val latencyMs: Double?,
    val receivedBytes: Long,
    val elapsedTimeMicros: Long
)