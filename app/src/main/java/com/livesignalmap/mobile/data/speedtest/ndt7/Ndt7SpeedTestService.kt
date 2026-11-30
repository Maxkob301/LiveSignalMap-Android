package com.livesignalmap.mobile.data.speedtest.ndt7

import com.livesignalmap.mobile.data.speedtest.ndt7.download.Ndt7DownloadClient
import com.livesignalmap.mobile.data.speedtest.ndt7.upload.Ndt7UploadClient
import com.livesignalmap.mobile.domain.model.SpeedTestResult
import com.livesignalmap.mobile.domain.service.SpeedTestService
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException

internal class Ndt7SpeedTestService(
    private val locateClient: Ndt7LocateClient,
    private val downloadClient: Ndt7DownloadClient,
    private val uploadClient: Ndt7UploadClient,
    private val maxServerAttempts: Int = 3,
    private val totalTimeoutMillis: Long = 90_000L
) : SpeedTestService {

    init {
        require(maxServerAttempts > 0) {
            "Maximum server attempts must be positive"
        }

        require(totalTimeoutMillis > 0) {
            "Total timeout must be positive"
        }
    }

    override suspend fun measure(): SpeedTestResult {
        return withTimeoutOrNull(totalTimeoutMillis) {
            measureWithFailover()
        } ?: throw IOException(
            "NDT7 speed test timed out"
        )
    }

    private suspend fun measureWithFailover(): SpeedTestResult {
        val servers = locateClient.locateServers()

        var lastException: IOException? = null

        for (server in servers.take(maxServerAttempts)) {
            currentCoroutineContext().ensureActive()

            try {
                val downloadResult = downloadClient.measure(
                    server.downloadUrl
                )

                val uploadResult = uploadClient.measure(
                    server.uploadUrl
                )

                currentCoroutineContext().ensureActive()

                return SpeedTestResult(
                    downloadMbps = downloadResult.downloadMbps,
                    uploadMbps = uploadResult.uploadMbps,
                    latencyMs = selectLatency(
                        downloadResult.latencyMs,
                        uploadResult.latencyMs
                    )
                )

            } catch (e: IOException) {
                currentCoroutineContext().ensureActive()

                lastException = e
            }
        }

        throw IOException(
            "NDT7 measurement failed on all attempted servers",
            lastException
        )
    }

    private fun selectLatency(
        downloadLatency: Double?,
        uploadLatency: Double?
    ): Double? {
        return when {
            downloadLatency == null -> uploadLatency
            uploadLatency == null -> downloadLatency
            else -> minOf(downloadLatency, uploadLatency)
        }
    }
}