package com.livesignalmap.mobile.data.speedtest.ndt7.upload

import com.livesignalmap.mobile.data.speedtest.ndt7.Ndt7HttpException
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.ByteString
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.io.IOException
import java.util.concurrent.TimeUnit

class Ndt7UploadClientTest {

    private lateinit var server: MockWebServer
    private lateinit var httpClient: OkHttpClient
    private lateinit var uploadClient: Ndt7UploadClient

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()

        httpClient = OkHttpClient.Builder()
            .build()

        uploadClient = Ndt7UploadClient(
            httpClient = httpClient,
            sender = Ndt7UploadSender(
                durationMillis = 2_000L,
                payloadSizeBytes = 1024,
                maxQueueSizeBytes = 4096L
            ),
            connectionTimeoutMillis = 3_000L,
            measurementTimeoutMillis = 5_000L
        )
    }

    @After
    fun tearDown() {
        httpClient.dispatcher.cancelAll()
        httpClient.connectionPool.evictAll()
        httpClient.dispatcher.executorService.shutdown()
        server.shutdown()
    }

    @Test
    fun successfulWebSocketConnection() = runBlocking {
        enqueueWebSocketResponse()

        val result = uploadClient.measure(uploadUrl())

        assertEquals(
            8.0,
            result.uploadMbps,
            0.000001
        )

        assertEquals(
            18.0,
            result.latencyMs!!,
            0.000001
        )

        assertEquals(
            1_000_000L,
            result.receivedBytes
        )

        assertEquals(
            1_000_000L,
            result.elapsedTimeMicros
        )
    }

    @Test
    fun requestContainsCorrectHeaders() = runBlocking {
        enqueueWebSocketResponse()

        uploadClient.measure(uploadUrl())

        val request = requireNotNull(
            server.takeRequest(3, TimeUnit.SECONDS)
        )

        assertEquals("GET", request.method)

        assertEquals(
            "/ndt/v7/upload?access_token=test-token",
            request.path
        )

        assertEquals(
            SUBPROTOCOL,
            request.getHeader("Sec-WebSocket-Protocol")
        )

        assertEquals(
            "LiveSignalMap/1.0",
            request.getHeader("User-Agent")
        )

        assertTrue(
            request.getHeader("Upgrade")
                .equals("websocket", ignoreCase = true)
        )
    }

    @Test
    fun missingSubprotocolThrowsException() {
        enqueueWebSocketResponse(
            subprotocol = null
        )

        val exception = assertThrows(
            IOException::class.java
        ) {
            runBlocking {
                uploadClient.measure(uploadUrl())
            }
        }

        assertEquals(
            "Invalid NDT7 WebSocket subprotocol",
            exception.message
        )
    }

    @Test
    fun incorrectSubprotocolThrowsException() {
        enqueueWebSocketResponse(
            subprotocol = "invalid.protocol"
        )

        val exception = assertThrows(
            IOException::class.java
        ) {
            runBlocking {
                uploadClient.measure(uploadUrl())
            }
        }

        assertEquals(
            "Invalid NDT7 WebSocket subprotocol",
            exception.message
        )
    }

    @Test
    fun rejectedConnectionKeepsSafeDiagnosticsWithoutLeakingTokenInStackTrace() {
        val token = "synthetic-token-from-status-line"
        server.enqueue(
            MockResponse()
                .setStatus("HTTP/1.1 403 Forbidden wss://localhost/ndt/v7/upload?access_token=$token")
        )

        val exception = assertThrows(
            IOException::class.java
        ) {
            runBlocking {
                uploadClient.measure(uploadUrl())
            }
        }

        assertEquals(
            "NDT7 upload WebSocket failed: HTTP 403",
            exception.message
        )

        assertEquals("ProtocolException", (exception as Ndt7HttpException).originalErrorType)
        assertNull(exception.cause)
        assertFalse(generateSequence<Throwable>(exception) { it.cause }.any {
            it.message.orEmpty().contains(token)
        })
        assertFalse(exception.stackTraceToString().contains(token))
    }

    private fun enqueueWebSocketResponse(
        subprotocol: String? = SUBPROTOCOL
    ) {
        val listener = object : WebSocketListener() {

            private var measurementSent = false

            override fun onOpen(
                webSocket: WebSocket,
                response: Response
            ) {
                // Ожидаем бинарные данные от клиента.
            }

            override fun onMessage(
                webSocket: WebSocket,
                bytes: ByteString
            ) {
                if (measurementSent) return

                measurementSent = true

                webSocket.send(
                    """
                    {
                        "AppInfo": {
                            "NumBytes": 1000000,
                            "ElapsedTime": 1000000
                        },
                        "TCPInfo": {
                            "MinRTT": 18000
                        }
                    }
                    """.trimIndent()
                )

                webSocket.close(1000, null)
            }

            override fun onClosing(
                webSocket: WebSocket,
                code: Int,
                reason: String
            ) {
                webSocket.close(code, null)
            }
        }

        val response = MockResponse()
            .withWebSocketUpgrade(listener)

        if (subprotocol != null) {
            response.addHeader(
                "Sec-WebSocket-Protocol",
                subprotocol
            )
        }

        server.enqueue(response)
    }

    private fun uploadUrl(): String {
        return server
            .url("/ndt/v7/upload?access_token=test-token")
            .toString()
            .replaceFirst("http://", "ws://")
    }

    private companion object {
        const val SUBPROTOCOL =
            "net.measurementlab.ndt.v7"
    }
}
