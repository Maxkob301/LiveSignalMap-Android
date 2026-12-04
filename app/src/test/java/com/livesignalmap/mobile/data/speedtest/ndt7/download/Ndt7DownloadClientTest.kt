package com.livesignalmap.mobile.data.speedtest.ndt7.download

import com.livesignalmap.mobile.data.speedtest.ndt7.MonotonicClock
import com.livesignalmap.mobile.data.speedtest.ndt7.Ndt7HttpException
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.ByteString.Companion.toByteString
import org.junit.After
import org.junit.Assert
import org.junit.Before
import org.junit.Test
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class Ndt7DownloadClientTest {

    private lateinit var mockWebServer: MockWebServer
    private lateinit var httpClient: OkHttpClient
    private lateinit var downloadClient: Ndt7DownloadClient

    @Before
    fun setUp() {
        mockWebServer = MockWebServer()
        mockWebServer.start()

        httpClient = OkHttpClient.Builder()
            .build()

        val clockCalls = AtomicInteger(0)

        downloadClient = Ndt7DownloadClient(
            httpClient = httpClient,
            clock = MonotonicClock {
                clockCalls.getAndIncrement()
                    .toLong() * 1_000_000_000L
            }
        )
    }

    @After
    fun tearDown() {
        httpClient.dispatcher.cancelAll()
        httpClient.connectionPool.evictAll()
        httpClient.dispatcher.executorService.shutdown()
        mockWebServer.shutdown()
    }

    @Test
    fun successfulWebSocketConnection() = runBlocking {
        enqueueWebSocket()

        val result = downloadClient.measure(downloadUrl())

        Assert.assertEquals(1, mockWebServer.requestCount)
        Assert.assertEquals(100_000L, result.receivedBytes)
    }

    @Test
    fun requestContainsCorrectHeaders() = runBlocking {
        enqueueWebSocket()

        downloadClient.measure(downloadUrl())

        val request = requireNotNull(
            mockWebServer.takeRequest(
                5,
                TimeUnit.SECONDS
            )
        )

        Assert.assertEquals("GET", request.method)

        Assert.assertEquals(
            "/ndt/v7/download?access_token=test-token",
            request.path
        )

        Assert.assertEquals(
            SUBPROTOCOL,
            request.getHeader("Sec-WebSocket-Protocol")
        )

        Assert.assertEquals(
            "LiveSignalMap/1.0",
            request.getHeader("User-Agent")
        )

        Assert.assertEquals(
            "websocket",
            request.getHeader("Upgrade")
        )
    }

    @Test
    fun missingSubprotocolThrowsException() {
        enqueueWebSocket(subprotocol = null)

        val exception = Assert.assertThrows(
            IOException::class.java
        ) {
            runBlocking {
                downloadClient.measure(downloadUrl())
            }
        }

        Assert.assertEquals(
            "Invalid NDT7 WebSocket subprotocol",
            exception.message
        )
    }

    @Test
    fun incorrectSubprotocolThrowsException() {
        enqueueWebSocket(
            subprotocol = "incorrect.protocol"
        )

        val exception = Assert.assertThrows(
            IOException::class.java
        ) {
            runBlocking {
                downloadClient.measure(downloadUrl())
            }
        }

        Assert.assertEquals(
            "Invalid NDT7 WebSocket subprotocol",
            exception.message
        )
    }

    @Test
    fun rejectedConnectionThrowsException() {
        mockWebServer.enqueue(
            MockResponse()
                .setResponseCode(403)
                .setBody("Forbidden")
        )

        val exception = Assert.assertThrows(
            IOException::class.java
        ) {
            runBlocking {
                downloadClient.measure(downloadUrl())
            }
        }

        Assert.assertEquals(
            "NDT7 download WebSocket failed: HTTP 403",
            exception.message
        )

        Assert.assertEquals("ProtocolException", (exception as Ndt7HttpException).originalErrorType)
        Assert.assertNull(exception.cause)
    }

    private fun downloadUrl(): String {
        return mockWebServer
            .url("/ndt/v7/download?access_token=test-token")
            .toString()
            .replaceFirst("http://", "ws://")
    }

    private fun enqueueWebSocket(
        subprotocol: String? = SUBPROTOCOL
    ) {
        val listener = object : WebSocketListener() {

            override fun onOpen(
                webSocket: WebSocket,
                response: Response
            ) {
                webSocket.send(
                    ByteArray(100_000).toByteString()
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
            response.setHeader(
                "Sec-WebSocket-Protocol",
                subprotocol
            )
        }

        mockWebServer.enqueue(response)
    }

    private companion object {
        const val SUBPROTOCOL =
            "net.measurementlab.ndt.v7"
    }
}
