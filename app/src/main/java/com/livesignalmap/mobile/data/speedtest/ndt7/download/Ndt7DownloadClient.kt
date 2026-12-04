package com.livesignalmap.mobile.data.speedtest.ndt7.download

import com.google.gson.Gson
import com.google.gson.JsonParseException
import com.livesignalmap.mobile.data.speedtest.ndt7.Ndt7HttpException
import com.livesignalmap.mobile.data.speedtest.ndt7.MonotonicClock
import com.livesignalmap.mobile.data.speedtest.ndt7.model.Ndt7DownloadResult
import com.livesignalmap.mobile.data.speedtest.ndt7.model.Ndt7Measurement
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import java.io.IOException
import java.util.logging.Logger

internal class Ndt7DownloadClient(
    private val httpClient: OkHttpClient,
    private val clock: MonotonicClock = MonotonicClock.SYSTEM,
    private val connectionTimeoutMillis: Long = 10_000L,
    private val measurementTimeoutMillis: Long = 30_000L,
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
    suspend fun measure(url: String): Ndt7DownloadResult {
        val connection = CompletableDeferred<Unit>()

        val result = CompletableDeferred<Ndt7DownloadResult>()

        val request = Request.Builder()
            .url(url)
            .header("Sec-WebSocket-Protocol", SUBPROTOCOL)
            .header("User-Agent", "LiveSignalMap/1.0")
            .build()

        val listener = createMeasurementListener(
            connection = connection,
            result = result
        )

        val webSocket = httpClient.newWebSocket(
            request,
            listener
        )

        try {
            withTimeoutOrNull(connectionTimeoutMillis) {
                connection.await()
            } ?: throw IOException(
                "NDT7 download connection timed out"
            )

            return withTimeoutOrNull(measurementTimeoutMillis) {
                result.await()
            } ?: throw IOException(
                "NDT7 download measurement timed out"
            )
        } finally {
            webSocket.cancel()
            connection.cancel()
            result.cancel()
        }
    }

    private fun createMeasurementListener(
        connection: CompletableDeferred<Unit>,
        result: CompletableDeferred<Ndt7DownloadResult>
    ): WebSocketListener {

        return object : WebSocketListener() {

            private var accumulator: Ndt7DownloadAccumulator? = null

            private var finalResult: Ndt7DownloadResult? = null

            private var receivedBytes = 0L
            private var binaryMessages = 0L
            private var textMessages = 0L

            private fun fail(
                webSocket: WebSocket,
                exception: IOException
            ) {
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

                accumulator = Ndt7DownloadAccumulator(clock)

                logger.info("Download WebSocket opened")

                connection.complete(Unit)
            }

            override fun onMessage(
                webSocket: WebSocket,
                bytes: ByteString
            ) {
                if (result.isCompleted) return

                receivedBytes += bytes.size.toLong()
                binaryMessages++

                if (binaryMessages == 1L || binaryMessages % 100L == 0L) {
                    logger.info(
                        "Download data: messages=$binaryMessages, " +
                                "bytes=$receivedBytes"
                    )
                }

                accumulator?.recordBytes(bytes.size)
            }

            override fun onMessage(
                webSocket: WebSocket,
                text: String
            ) {
                if (result.isCompleted) return

                textMessages++

                logger.info(
                    "Download statistics: " +
                            "textMessages=$textMessages, " +
                            "binaryMessages=$binaryMessages, " +
                            "receivedBytes=$receivedBytes"
                )

                if (text.length > MAX_TEXT_MESSAGE_LENGTH) {
                    fail(
                        webSocket,
                        IOException(
                            "NDT7 measurement message is too large"
                        )
                    )
                    return
                }

                val measurement = try {
                    gson.fromJson(
                        text,
                        Ndt7Measurement::class.java
                    )
                } catch (e: JsonParseException) {
                    fail(
                        webSocket,
                        IOException(
                            "Invalid NDT7 measurement message"
                        )
                    )
                    return
                }

                if (measurement != null) {
                    accumulator?.recordMeasurement(measurement)
                }
            }

            override fun onClosing(
                webSocket: WebSocket,
                code: Int,
                reason: String
            ) {
                logger.info(
                    "Download onClosing: code=$code, " +
                            "bytes=$receivedBytes, " +
                            "binaryMessages=$binaryMessages, " +
                            "textMessages=$textMessages"
                )
                if (result.isCompleted) return

                if (code != 1000) {
                    fail(
                        webSocket,
                        IOException(
                            "NDT7 download closed unexpectedly"
                        )
                    )
                    return
                }

                try {
                    finalResult = accumulator?.buildResult()
                        ?: throw IOException(
                            "NDT7 download was not initialized"
                        )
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
                logger.info("Download onClosed: code=$code")
                val completedResult = finalResult

                if (code == 1000 && completedResult != null) {
                    result.complete(completedResult)
                } else {
                    fail(
                        webSocket,
                        IOException(
                            "NDT7 download did not complete"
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
                    response?.let {
                        Ndt7HttpException("NDT7 download WebSocket failed: HTTP", it, t)
                    } ?: IOException("NDT7 download WebSocket failed", t)
                )
            }
        }
    }

    private companion object {
        const val SUBPROTOCOL =
            "net.measurementlab.ndt.v7"

        const val MAX_TEXT_MESSAGE_LENGTH =
            64 * 1024
    }
}
