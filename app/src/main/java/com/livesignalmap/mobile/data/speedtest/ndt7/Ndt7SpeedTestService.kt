package com.livesignalmap.mobile.data.speedtest.ndt7

import com.livesignalmap.mobile.data.speedtest.ndt7.download.Ndt7DownloadClient
import com.livesignalmap.mobile.data.speedtest.ndt7.upload.Ndt7UploadClient
import com.livesignalmap.mobile.domain.model.SpeedTestResult
import com.livesignalmap.mobile.domain.service.SpeedTestService
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.util.logging.Logger

internal class Ndt7SpeedTestService(
    private val locateClient: Ndt7LocateClient,
    private val downloadClient: Ndt7DownloadClient,
    private val uploadClient: Ndt7UploadClient,
    private val maxServerAttempts: Int = 3,
    private val totalTimeoutMillis: Long = 90_000L
) : SpeedTestService {
    private val logger = Logger.getLogger("NDT7")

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
        logger.info("Locate started")

        val servers = locateClient.locateServers()

        logger.info("Locate completed: ${servers.size} servers")

        var lastException: IOException? = null

        for ((index, server) in servers.take(maxServerAttempts).withIndex()) {
            currentCoroutineContext().ensureActive()

            try {
                logger.info(
                    "Attempt ${index + 1}: Download started"
                )

                val downloadResult = downloadClient.measure(
                    server.downloadUrl
                )

                logger.info("Download completed")
                logger.info("Upload started")

                val uploadResult = uploadClient.measure(
                    server.uploadUrl
                )

                logger.info("Upload completed")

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

                logger.warning(
                    "Attempt ${index + 1} failed: " +
                            e.message.orEmpty()
                                .replace(
                                    Regex("(?i)(wss?|https?)://\\S+"),
                                    "[REDACTED_URL]"
                                )
                )

                var cause = e.cause

                while (cause != null) {
                    logger.warning(
                        "Cause: ${cause.javaClass.simpleName}: " +
                                cause.message.orEmpty()
                                    .replace(
                                        Regex("(?i)(wss?|https?)://\\S+"),
                                        "[REDACTED_URL]"
                                    )
                    )

                    cause = cause.cause
                }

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