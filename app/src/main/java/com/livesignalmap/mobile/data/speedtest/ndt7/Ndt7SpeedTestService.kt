package com.livesignalmap.mobile.data.speedtest.ndt7

import com.livesignalmap.mobile.data.speedtest.ndt7.download.Ndt7DownloadClient
import com.livesignalmap.mobile.data.speedtest.ndt7.model.Ndt7DownloadResult
import com.livesignalmap.mobile.data.speedtest.ndt7.model.Ndt7Server
import com.livesignalmap.mobile.data.speedtest.ndt7.upload.Ndt7UploadClient
import com.livesignalmap.mobile.domain.exception.MeasurementRateLimitedException
import com.livesignalmap.mobile.domain.model.SpeedTestResult
import com.livesignalmap.mobile.domain.service.SpeedTestService
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.time.Duration
import java.time.Instant
import java.util.concurrent.atomic.AtomicReference
import java.util.logging.Logger

internal class Ndt7SpeedTestService(
    private val locateClient: Ndt7LocateClient,
    private val downloadClient: Ndt7DownloadClient,
    private val uploadClient: Ndt7UploadClient,
    private val maxServerAttempts: Int = 3,
    private val totalTimeoutMillis: Long = 90_000L,
    private val now: () -> Instant = Instant::now,
    private val reserveAdditionalDownload: suspend () -> Unit = {}
) : SpeedTestService {
    private val logger = Logger.getLogger("NDT7")
    private val retryNotBefore = AtomicReference(Instant.MIN)

    init {
        require(maxServerAttempts > 0) {
            "Maximum server attempts must be positive"
        }

        require(totalTimeoutMillis > 0) {
            "Total timeout must be positive"
        }
    }

    override suspend fun measure(): SpeedTestResult {
        currentCoroutineContext().ensureActive()
        val retryAt = retryNotBefore.get()
        val startedAt = now()
        if (startedAt < retryAt) {
            throw MeasurementRateLimitedException(Duration.between(startedAt, retryAt))
        }
        return try {
            withTimeoutOrNull(totalTimeoutMillis) {
                measureWithFailover()
            } ?: throw IOException("NDT7 speed test timed out")
        } catch (e: Ndt7HttpException) {
            if (e.statusCode != 429) throw e
            val limitedAt = now()
            val deadline = e.retryAt(limitedAt)?.let { retryAt ->
                retryNotBefore.updateAndGet { maxOf(it, retryAt) }
            }
            if (deadline != null) {
                logger.warning("HTTP ${e.statusCode}: Retry-After until $deadline")
            }
            val remaining = deadline?.let {
                maxOf(Duration.ZERO, Duration.between(limitedAt, it))
            }
            throw MeasurementRateLimitedException(remaining, e)
        }
    }

    private suspend fun measureWithFailover(): SpeedTestResult {
        var servers = locateServers()
        val attemptedMachines = mutableSetOf<String>()
        var refreshed = false
        var server: Ndt7Server? = null
        var downloadResult: Ndt7DownloadResult? = null
        var lastException: IOException? = null
        var downloadAttempted = false
        while (true) {
            currentCoroutineContext().ensureActive()
            val target = if (server != null) {
                server
            } else {
                if (attemptedMachines.size >= maxServerAttempts) break
                val next = servers.firstOrNull { it.machine !in attemptedMachines } ?: break
                attemptedMachines.add(next.machine)
                next
            }

            try {
                if (downloadResult == null) {
                    checkUrlExpiry(target.downloadUrl)
                    if (downloadAttempted) reserveAdditionalDownload()
                    downloadAttempted = true
                    logger.info("Attempt ${attemptedMachines.size}: Download started")
                    downloadResult = downloadClient.measure(target.downloadUrl)
                    logger.info("Download completed")
                }
                checkUrlExpiry(target.uploadUrl)
                logger.info("Upload started")
                val uploadResult = uploadClient.measure(target.uploadUrl)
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
                logAttemptFailure(attemptedMachines.size, e)
                lastException = e
                if (e is Ndt7HttpException && e.statusCode == 429) throw e

                val unauthorized = e is Ndt7HttpException && e.statusCode == 401
                if (unauthorized && refreshed) throw e

                if (!refreshed && (unauthorized || e is ExpiredUrlException)) {
                    refreshed = true
                    logger.info("Refreshing Locate URLs")
                    servers = locateServers()
                    server = servers.firstOrNull { it.machine == target.machine }
                    // Сохраняем Download только для продолжения на той же машине.
                    if (server != null) continue
                }
                server = null
                downloadResult = null
            }
        }

        throw IOException(
            "NDT7 measurement failed on all attempted servers",
            lastException
        )
    }

    private suspend fun locateServers(): List<Ndt7Server> {
        currentCoroutineContext().ensureActive()
        logger.info("Locate started")
        return locateClient.locateServers().also {
            logger.info("Locate completed: ${it.size} servers")
        }
    }

    private suspend fun checkUrlExpiry(url: String) {
        currentCoroutineContext().ensureActive()
        if (isNdt7UrlExpired(url, now())) throw ExpiredUrlException()
    }

    private fun logAttemptFailure(attempt: Int, exception: IOException) {
        val error = if (exception is Ndt7HttpException) {
            "HTTP ${exception.statusCode}"
        } else {
            exception.javaClass.simpleName
        }
        logger.warning("Attempt $attempt failed: $error")
        if (exception is Ndt7HttpException) {
            exception.originalErrorType?.let { type ->
                logger.warning("Cause: $type: HTTP ${exception.statusCode}")
            }
        }
        var cause = exception.cause
        while (cause != null) {
            logger.warning("Cause: ${cause.javaClass.simpleName}")
            cause = cause.cause
        }
    }

    private class ExpiredUrlException : IOException("Signed NDT7 URL has expired")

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
