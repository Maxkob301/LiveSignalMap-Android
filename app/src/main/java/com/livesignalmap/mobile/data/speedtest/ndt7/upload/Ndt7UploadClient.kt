package com.livesignalmap.mobile.data.speedtest.ndt7.upload

import com.google.gson.Gson
import com.google.gson.JsonParseException
import com.google.gson.JsonParser
import com.livesignalmap.mobile.data.speedtest.ndt7.Ndt7HttpException
import com.livesignalmap.mobile.data.speedtest.ndt7.metrics.MetricsCalculator
import com.livesignalmap.mobile.data.speedtest.ndt7.metrics.Ndt7MetricsCalculator
import com.livesignalmap.mobile.data.speedtest.ndt7.model.Ndt7Measurement
import com.livesignalmap.mobile.data.speedtest.ndt7.model.Ndt7UploadResult
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import java.io.IOException
import java.net.ProtocolException
import java.util.logging.Logger
import javax.net.ssl.SSLException

internal class Ndt7UploadClient(
    private val httpClient: OkHttpClient,
    private val sender: Ndt7UploadSender = Ndt7UploadSender(
        payloadSizeBytes = 8 * 1024
    ),
    private val metricsCalculator: MetricsCalculator =
        Ndt7MetricsCalculator,
    private val connectionTimeoutMillis: Long = 10_000L,
    private val measurementTimeoutMillis: Long = 13_000L,
    private val gson: Gson = Gson()
) {
    private val logger = Logger.getLogger("NDT7")

    init {
        require(connectionTimeoutMillis > 0) {
            "Connection timeout must be positive"
        }

        require(measurementTimeoutMillis > 0) {
            "Measurement timeout must be positive"
        }
    }

    suspend fun measure(url: String): Ndt7UploadResult =
        coroutineScope {
            val connection = CompletableDeferred<Unit>()
            val completion = Completion()

            val request = Request.Builder()
                .url(url)
                .header("Sec-WebSocket-Protocol", SUBPROTOCOL)
                .header("User-Agent", "LiveSignalMap/1.0")
                .build()

            val listener = createMeasurementListener(
                connection = connection,
                completion = completion
            )

            val webSocket = httpClient.newWebSocket(
                request,
                listener
            )

            try {
                withTimeoutOrNull(connectionTimeoutMillis) {
                    connection.await()
                } ?: throw IOException(
                    "NDT7 upload connection timed out"
                )

                val senderJob = launch(Dispatchers.IO) {
                    try {
                        if (!completion.isClosing()) {
                            sender.send(webSocket)
                        }
                        if (completion.requestLocalClose()) {
                            webSocket.close(1000, null)
                        }
                    } catch (exception: IOException) {
                        completion.senderFailed(exception)
                    }
                }

                try {
                    val finished = withTimeoutOrNull(measurementTimeoutMillis) {
                        completion.await()
                    }
                    ensureActive()
                    if (finished == null) {
                        completion.deadlineReached()
                    }
                    ensureActive()
                    val result = completion.result()
                    if (completion.wasRecovered()) {
                        logger.warning("Upload result recovered after incomplete WebSocket close")
                    }
                    result
                } finally {
                    senderJob.cancel()
                }
            } finally {
                webSocket.cancel()
                connection.cancel()
                completion.cancel()
            }
        }

    private fun createMeasurementListener(
        connection: CompletableDeferred<Unit>,
        completion: Completion
    ): WebSocketListener {

        return object : WebSocketListener() {

            private val accumulator =
                Ndt7UploadAccumulator(metricsCalculator)

            private var textMessages = 0L

            private fun fail(exception: IOException) {
                completion.onFailure(exception, recoverable = false)
                connection.completeExceptionally(exception)
            }

            override fun onOpen(
                webSocket: WebSocket,
                response: Response
            ) {
                val selectedProtocol =
                    response.header("Sec-WebSocket-Protocol")

                if (selectedProtocol != SUBPROTOCOL) {
                    fail(
                        IOException(
                            "Invalid NDT7 WebSocket subprotocol"
                        )
                    )
                    return
                }
                logger.info("Upload WebSocket opened")

                connection.complete(Unit)
            }

            override fun onMessage(
                webSocket: WebSocket,
                bytes: ByteString
            ) {
                if (completion.isFinished()) return

                fail(
                    IOException(
                        "Unexpected binary message during upload"
                    )
                )
            }

            override fun onMessage(
                webSocket: WebSocket,
                text: String
            ) {
                if (completion.isFinished()) return

                if (text.length > MAX_TEXT_MESSAGE_LENGTH) {
                    fail(
                        IOException("NDT7 measurement message is too large")
                    )
                    return
                }

                textMessages++
                logMeasurement(text)

                val measurement = try {
                    gson.fromJson(text, Ndt7Measurement::class.java)
                } catch (e: JsonParseException) {
                    fail(
                        IOException("Invalid NDT7 measurement message")
                    )
                    return
                }

                if (measurement != null) {
                    accumulator.recordMeasurement(measurement)
                }
            }
            override fun onClosing(
                webSocket: WebSocket,
                code: Int,
                reason: String
            ) {
                completion.onClosing(code, accumulator::buildResult)
                logger.info(
                    "Upload onClosing: code=$code, " +
                            "textMessages=$textMessages"
                )
                if (completion.hasPeerResult()) {
                    webSocket.close(1000, null)
                }
            }

            override fun onClosed(
                webSocket: WebSocket,
                code: Int,
                reason: String
            ) {
                logger.info("Upload onClosed: code=$code")
                completion.onClosed(code)
            }

            override fun onFailure(
                webSocket: WebSocket,
                t: Throwable,
                response: Response?
            ) {
                val exception = response?.let {
                    Ndt7HttpException("NDT7 upload WebSocket failed: HTTP", it, t)
                } ?: IOException("NDT7 upload WebSocket failed", t)
                val recoverable = response == null && t is IOException &&
                        t !is ProtocolException && t !is SSLException
                completion.onFailure(exception, recoverable)
                connection.completeExceptionally(exception)
            }
            private fun logMeasurement(text: String) {
                try {
                    val root = JsonParser.parseString(text).asJsonObject

                    val appInfo = root.get("AppInfo")
                        ?.takeIf { it.isJsonObject }
                        ?.asJsonObject

                    val tcpInfo = root.get("TCPInfo")
                        ?.takeIf { it.isJsonObject }
                        ?.asJsonObject

                    logger.info(
                        "Upload statistics: " +
                                "message=$textMessages, " +
                                "hasAppInfo=${appInfo != null}, " +
                                "appBytes=${appInfo?.get("NumBytes")}, " +
                                "appElapsedTime=${appInfo?.get("ElapsedTime")}, " +
                                "hasTCPInfo=${tcpInfo != null}, " +
                                "tcpBytesReceived=${tcpInfo?.get("BytesReceived")}, " +
                                "tcpElapsedTime=${tcpInfo?.get("ElapsedTime")}, " +
                                "minRTT=${tcpInfo?.get("MinRTT")}"
                    )
                } catch (e: RuntimeException) {
                    logger.warning(
                        "Upload statistics inspection failed: " +
                                e.javaClass.simpleName
                    )
                }
            }
        }
    }

    internal class Completion {
        private val finished = CompletableDeferred<Unit>()
        private var outcome: Result<Ndt7UploadResult>? = null
        private var peerResult: Ndt7UploadResult? = null
        private var closedNormally = false
        private var closing = false
        private var recovered = false

        @Synchronized
        fun isClosing(): Boolean = closing || outcome != null

        @Synchronized
        fun isFinished(): Boolean = outcome != null || finished.isCancelled

        @Synchronized
        fun requestLocalClose(): Boolean {
            if (isClosing()) return false
            closing = true
            return true
        }

        @Synchronized
        fun hasPeerResult(): Boolean = peerResult != null

        fun onClosing(code: Int, buildResult: () -> Ndt7UploadResult) = resolve {
            closing = true
            if (code != 1000) {
                return@resolve Result.failure(IOException("NDT7 upload closed unexpectedly"))
            }
            val result = try {
                buildResult()
            } catch (exception: IOException) {
                return@resolve Result.failure(exception)
            }
            peerResult = result
            if (closedNormally) Result.success(result) else null
        }

        fun onClosed(code: Int) = resolve {
            closing = true
            if (code != 1000) {
                return@resolve Result.failure(IOException("NDT7 upload did not complete"))
            }
            closedNormally = true
            peerResult?.let { Result.success(it) }
        }

        fun onFailure(exception: IOException, recoverable: Boolean) = resolve {
            if (recoverable) recoverOrFail(exception) else Result.failure(exception)
        }

        fun senderFailed(exception: IOException) = resolve {
            if (closing) null else Result.failure(exception)
        }

        fun deadlineReached() = resolve {
            recoverOrFail(IOException("NDT7 upload measurement timed out"))
        }

        suspend fun await() = finished.await()

        @Synchronized
        fun result(): Ndt7UploadResult = checkNotNull(outcome).getOrThrow()

        @Synchronized
        fun wasRecovered(): Boolean = recovered

        fun cancel() {
            finished.cancel()
        }

        private fun recoverOrFail(exception: IOException): Result<Ndt7UploadResult> {
            val result = peerResult ?: return Result.failure(exception)
            recovered = true
            return Result.success(result)
        }

        private inline fun resolve(decide: () -> Result<Ndt7UploadResult>?) {
            val completed = synchronized(this) {
                if (isFinished()) return
                outcome = decide()
                outcome != null
            }
            if (completed) finished.complete(Unit)
        }
    }

    private companion object {
        const val SUBPROTOCOL =
            "net.measurementlab.ndt.v7"

        const val MAX_TEXT_MESSAGE_LENGTH = 64 * 1024
    }
}
