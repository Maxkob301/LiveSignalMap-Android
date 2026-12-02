package com.livesignalmap.mobile.data.speedtest.ndt7.upload

import com.google.gson.Gson
import com.google.gson.JsonParseException
import com.livesignalmap.mobile.data.speedtest.ndt7.metrics.MetricsCalculator
import com.livesignalmap.mobile.data.speedtest.ndt7.metrics.Ndt7MetricsCalculator
import com.livesignalmap.mobile.data.speedtest.ndt7.model.Ndt7Measurement
import com.livesignalmap.mobile.data.speedtest.ndt7.model.Ndt7UploadResult
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean
import com.google.gson.JsonParser
import java.util.logging.Logger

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
            val result =
                CompletableDeferred<Ndt7UploadResult>()

            val closing = AtomicBoolean(false)

            val request = Request.Builder()
                .url(url)
                .header("Sec-WebSocket-Protocol", SUBPROTOCOL)
                .header("User-Agent", "LiveSignalMap/1.0")
                .build()

            val listener = createMeasurementListener(
                connection = connection,
                result = result,
                closing = closing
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

                withTimeoutOrNull(measurementTimeoutMillis) {

                    val senderJob = launch(Dispatchers.IO) {
                        try {
                            if (!closing.get()) {
                                sender.send(webSocket)
                            }

                            if (
                                closing.compareAndSet(
                                    false,
                                    true
                                )
                            ) {
                                webSocket.close(1000, null)
                            }
                        } catch (e: IOException) {
                            if (
                                closing.compareAndSet(
                                    false,
                                    true
                                )
                            ) {
                                result.completeExceptionally(e)
                                webSocket.cancel()
                            }
                        }
                    }

                    try {
                        result.await()
                    } finally {
                        senderJob.cancelAndJoin()
                    }

                } ?: throw IOException(
                    "NDT7 upload measurement timed out"
                )

            } finally {
                closing.set(true)
                webSocket.cancel()
                connection.cancel()
                result.cancel()
            }
        }

    private fun createMeasurementListener(
        connection: CompletableDeferred<Unit>,
        result: CompletableDeferred<Ndt7UploadResult>,
        closing: AtomicBoolean
    ): WebSocketListener {

        return object : WebSocketListener() {

            private val accumulator =
                Ndt7UploadAccumulator(metricsCalculator)

            private var finalResult: Ndt7UploadResult? = null

            private var textMessages = 0L

            private fun fail(
                webSocket: WebSocket,
                exception: IOException
            ) {
                closing.set(true)
                connection.completeExceptionally(exception)
                result.completeExceptionally(exception)
                webSocket.cancel()
            }

            override fun onOpen(
                webSocket: WebSocket,
                response: Response
            ) {
                val selectedProtocol =
                    response.header("Sec-WebSocket-Protocol")

                if (selectedProtocol != SUBPROTOCOL) {
                    fail(
                        webSocket,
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
                if (result.isCompleted) return

                fail(
                    webSocket,
                    IOException(
                        "Unexpected binary message during upload"
                    )
                )
            }

            override fun onMessage(
                webSocket: WebSocket,
                text: String
            ) {
                if (result.isCompleted) return

                if (text.length > MAX_TEXT_MESSAGE_LENGTH) {
                    fail(
                        webSocket,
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
                        webSocket,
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
                logger.info(
                    "Upload onClosing: code=$code, " +
                            "textMessages=$textMessages"
                )
                closing.set(true)

                if (result.isCompleted) return

                if (code != 1000) {
                    fail(
                        webSocket,
                        IOException(
                            "NDT7 upload closed unexpectedly"
                        )
                    )
                    return
                }

                try {
                    finalResult = accumulator.buildResult()
                } catch (e: IOException) {
                    fail(webSocket, e)
                    return
                }

                webSocket.close(1000, null)
            }

            override fun onClosed(
                webSocket: WebSocket,
                code: Int,
                reason: String
            ) {
                logger.info("Upload onClosed: code=$code")
                val completedResult = finalResult

                if (code == 1000 && completedResult != null) {
                    result.complete(completedResult)
                } else {
                    fail(
                        webSocket,
                        IOException(
                            "NDT7 upload did not complete"
                        )
                    )
                }
            }

            override fun onFailure(
                webSocket: WebSocket,
                t: Throwable,
                response: Response?
            ) {
                fail(
                    webSocket,
                    IOException(
                        "NDT7 upload WebSocket failed" +
                                (response?.let { ": HTTP ${it.code}" } ?: ""),
                        t
                    )
                )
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

    private companion object {
        const val SUBPROTOCOL =
            "net.measurementlab.ndt.v7"

        const val MAX_TEXT_MESSAGE_LENGTH = 64 * 1024
    }
}