package com.livesignalmap.mobile.data.speedtest.ndt7.download

import com.livesignalmap.mobile.data.speedtest.ndt7.MonotonicClock
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import okio.ByteString.Companion.toByteString
import org.junit.After
import org.junit.Assert
import org.junit.Before
import org.junit.Test
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class Ndt7DownloadMeasurementTest {

    private lateinit var mockWebServer: MockWebServer
    private lateinit var httpClient: OkHttpClient
    private lateinit var downloadClient: Ndt7DownloadClient

    @Before
    fun setUp() {
        mockWebServer = MockWebServer()
        mockWebServer.start()

        httpClient = OkHttpClient.Builder()
            .build()

        downloadClient = Ndt7DownloadClient(
            httpClient = httpClient,
            clock = TestMonotonicClock()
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
    fun successfulDownloadReturnsCorrectResult() = runBlocking {
        enqueueMeasurement(
            binaryMessages = listOf(1_000_000),
            textMessages = listOf(
                """
                {
                    "TCPInfo": {
                        "MinRTT": 18000
                    }
                }
                """.trimIndent()
            )
        )

        val result = downloadClient.measure(downloadUrl())

        Assert.assertEquals(
            1_000_000L,
            result.receivedBytes
        )

        Assert.assertEquals(
            1_000_000L,
            result.elapsedTimeMicros
        )

        Assert.assertEquals(
            8.0,
            result.downloadMbps,
            0.000001
        )

        Assert.assertEquals(
            18.0,
            requireNotNull(result.latencyMs),
            0.000001
        )
    }

    @Test
    fun multipleBinaryMessagesAreAccumulated() = runBlocking {
        enqueueMeasurement(
            binaryMessages = listOf(
                100_000,
                200_000,
                700_000
            )
        )

        val result = downloadClient.measure(downloadUrl())

        Assert.assertEquals(
            1_000_000L,
            result.receivedBytes
        )

        Assert.assertEquals(
            8.0,
            result.downloadMbps,
            0.000001
        )
    }

    @Test
    fun downloadWithoutTcpStatisticsReturnsNullLatency() = runBlocking {
        enqueueMeasurement(
            binaryMessages = listOf(1_000_000)
        )

        val result = downloadClient.measure(downloadUrl())

        Assert.assertEquals(
            8.0,
            result.downloadMbps,
            0.000001
        )

        Assert.assertNull(result.latencyMs)
    }

    @Test
    fun minimumLatencyIsSelectedFromMultipleMessages() = runBlocking {
        enqueueMeasurement(
            binaryMessages = listOf(1_000_000),
            textMessages = listOf(
                """{"TCPInfo":{"MinRTT":24000}}""",
                """{"TCPInfo":{"MinRTT":16000}}""",
                """{"TCPInfo":{"MinRTT":19000}}"""
            )
        )

        val result = downloadClient.measure(downloadUrl())

        Assert.assertEquals(
            16.0,
            requireNotNull(result.latencyMs),
            0.000001
        )
    }

    @Test
    fun malformedJsonThrowsException() {
        enqueueMeasurement(
            binaryMessages = listOf(100_000),
            textMessages = listOf(
                """{"TCPInfo":"""
            )
        )

        val exception = Assert.assertThrows(
            IOException::class.java
        ) {
            runBlocking {
                downloadClient.measure(downloadUrl())
            }
        }

        Assert.assertEquals(
            "Invalid NDT7 measurement message",
            exception.message
        )
    }

    @Test
    fun emptyDownloadThrowsException() {
        enqueueMeasurement(
            binaryMessages = emptyList()
        )

        val exception = Assert.assertThrows(
            IOException::class.java
        ) {
            runBlocking {
                downloadClient.measure(downloadUrl())
            }
        }

        Assert.assertEquals(
            "No download data received",
            exception.message
        )
    }

    @Test
    fun unexpectedCloseCodeThrowsException() {
        enqueueMeasurement(
            binaryMessages = listOf(100_000),
            closeCode = 1011
        )

        val exception = Assert.assertThrows(
            IOException::class.java
        ) {
            runBlocking {
                downloadClient.measure(downloadUrl())
            }
        }

        Assert.assertEquals(
            "NDT7 download closed unexpectedly",
            exception.message
        )
    }

    private fun downloadUrl(): String {
        return mockWebServer
            .url("/ndt/v7/download?access_token=test-token")
            .toString()
            .replaceFirst("http://", "ws://")
    }

    private fun enqueueMeasurement(
        binaryMessages: List<Int>,
        textMessages: List<String> = emptyList(),
        closeCode: Int = 1000
    ) {
        val listener = object : WebSocketListener() {

            override fun onOpen(
                webSocket: WebSocket,
                response: Response
            ) {
                binaryMessages.forEach { size ->
                    webSocket.send(
                        ByteArray(size).toByteString()
                    )
                }

                textMessages.forEach { message ->
                    webSocket.send(message)
                }

                webSocket.close(closeCode, null)
            }

            override fun onClosing(
                webSocket: WebSocket,
                code: Int,
                reason: String
            ) {
                webSocket.close(code, null)
            }
        }

        mockWebServer.enqueue(
            MockResponse()
                .withWebSocketUpgrade(listener)
                .setHeader(
                    "Sec-WebSocket-Protocol",
                    SUBPROTOCOL
                )
        )
    }

    @Test
    fun connectionTimeoutThrowsIOException() {
        val shortTimeoutClient = Ndt7DownloadClient(
            httpClient = httpClient,
            connectionTimeoutMillis = 500L
        )

        mockWebServer.enqueue(
            MockResponse()
                .setSocketPolicy(SocketPolicy.NO_RESPONSE)
        )

        val exception = Assert.assertThrows(
            IOException::class.java
        ) {
            runBlocking {
                shortTimeoutClient.measure(downloadUrl())
            }
        }

        Assert.assertEquals(
            "NDT7 download connection timed out",
            exception.message
        )
    }

    @Test
    fun measurementTimeoutThrowsIOException() {
        val shortTimeoutClient = Ndt7DownloadClient(
            httpClient = httpClient,
            measurementTimeoutMillis = 500L
        )

        mockWebServer.enqueue(
            MockResponse()
                .withWebSocketUpgrade(
                    object : WebSocketListener() {

                        override fun onOpen(
                            webSocket: WebSocket,
                            response: Response
                        ) {
                            webSocket.send(
                                ByteArray(100_000).toByteString()
                            )
                        }
                    }
                )
                .setHeader(
                    "Sec-WebSocket-Protocol",
                    SUBPROTOCOL
                )
        )

        val exception = Assert.assertThrows(
            IOException::class.java
        ) {
            runBlocking {
                shortTimeoutClient.measure(downloadUrl())
            }
        }

        Assert.assertEquals(
            "NDT7 download measurement timed out",
            exception.message
        )
    }

    @Test
    fun cancellationDuringConnectionReleasesNetworkCall() =
        runBlocking {

            val idleLatch = CountDownLatch(1)

            httpClient.dispatcher.idleCallback = Runnable {
                idleLatch.countDown()
            }

            mockWebServer.enqueue(
                MockResponse()
                    .setSocketPolicy(SocketPolicy.NO_RESPONSE)
            )

            val job = launch(
                start = CoroutineStart.UNDISPATCHED
            ) {
                downloadClient.measure(downloadUrl())
            }

            try {
                requireNotNull(
                    mockWebServer.takeRequest(
                        5,
                        TimeUnit.SECONDS
                    )
                )

                Assert.assertEquals(
                    1,
                    httpClient.dispatcher.runningCallsCount()
                )

                withTimeout(5_000L) {
                    job.cancelAndJoin()
                }

                Assert.assertTrue(job.isCancelled)

                Assert.assertTrue(
                    "Network call must finish after cancellation",
                    idleLatch.await(
                        5,
                        TimeUnit.SECONDS
                    )
                )

                Assert.assertEquals(
                    0,
                    httpClient.dispatcher.runningCallsCount()
                )
            } finally {
                job.cancelAndJoin()
                httpClient.dispatcher.idleCallback = null
            }
        }

    @Test
    fun cancellationDuringMeasurementClosesWebSocket() =
        runBlocking {

            val connectionOpened = CountDownLatch(1)
            val connectionTerminated = CountDownLatch(1)

            val listener = object : WebSocketListener() {

                override fun onOpen(
                    webSocket: WebSocket,
                    response: Response
                ) {
                    webSocket.send(
                        ByteArray(100_000).toByteString()
                    )

                    connectionOpened.countDown()
                }

                override fun onFailure(
                    webSocket: WebSocket,
                    t: Throwable,
                    response: Response?
                ) {
                    connectionTerminated.countDown()
                }

                override fun onClosed(
                    webSocket: WebSocket,
                    code: Int,
                    reason: String
                ) {
                    connectionTerminated.countDown()
                }
            }

            mockWebServer.enqueue(
                MockResponse()
                    .withWebSocketUpgrade(listener)
                    .setHeader(
                        "Sec-WebSocket-Protocol",
                        SUBPROTOCOL
                    )
            )

            val job = launch(
                start = CoroutineStart.UNDISPATCHED
            ) {
                downloadClient.measure(downloadUrl())
            }

            try {
                Assert.assertTrue(
                    "WebSocket must be opened",
                    connectionOpened.await(
                        5,
                        TimeUnit.SECONDS
                    )
                )

                Assert.assertTrue(job.isActive)

                withTimeout(5_000L) {
                    job.cancelAndJoin()
                }

                Assert.assertTrue(job.isCancelled)

                Assert.assertTrue(
                    "Server must detect connection termination",
                    connectionTerminated.await(
                        5,
                        TimeUnit.SECONDS
                    )
                )
            } finally {
                job.cancelAndJoin()
            }
        }
    @Test
    fun oversizedTextMessageThrowsException() {
        val oversizedMessage = " ".repeat(65_537)

        enqueueMeasurement(
            binaryMessages = listOf(100_000),
            textMessages = listOf(oversizedMessage)
        )

        val exception = Assert.assertThrows(
            IOException::class.java
        ) {
            runBlocking {
                downloadClient.measure(downloadUrl())
            }
        }

        Assert.assertEquals(
            "NDT7 measurement message is too large",
            exception.message
        )
    }

    @Test
    fun textMessageAtMaximumLengthIsAccepted() =
        runBlocking {

            val json =
                """{"TCPInfo":{"MinRTT":18000}}"""

            val paddedMessage =
                json.padEnd(65_536, ' ')

            enqueueMeasurement(
                binaryMessages = listOf(1_000_000),
                textMessages = listOf(paddedMessage)
            )

            val result =
                downloadClient.measure(downloadUrl())

            Assert.assertEquals(
                8.0,
                result.downloadMbps,
                0.000001
            )

            Assert.assertEquals(
                18.0,
                requireNotNull(result.latencyMs),
                0.000001
            )
        }
    @Test
    fun repeatedMeasurementsDoNotShareState() = runBlocking {
        enqueueMeasurement(
            binaryMessages = listOf(1_000_000),
            textMessages = listOf(
                """{"TCPInfo":{"MinRTT":18000}}"""
            )
        )

        enqueueMeasurement(
            binaryMessages = listOf(500_000)
        )

        val firstResult =
            downloadClient.measure(downloadUrl())

        val secondResult =
            downloadClient.measure(downloadUrl())

        Assert.assertEquals(
            1_000_000L,
            firstResult.receivedBytes
        )

        Assert.assertEquals(
            500_000L,
            secondResult.receivedBytes
        )

        Assert.assertEquals(
            8.0,
            firstResult.downloadMbps,
            0.000001
        )

        Assert.assertEquals(
            4.0,
            secondResult.downloadMbps,
            0.000001
        )

        Assert.assertEquals(
            18.0,
            requireNotNull(firstResult.latencyMs),
            0.000001
        )

        Assert.assertNull(secondResult.latencyMs)

        Assert.assertEquals(2, mockWebServer.requestCount)
    }

    @Test
    fun concurrentMeasurementsDoNotShareState() = runBlocking {
        val concurrentClient = Ndt7DownloadClient(
            httpClient = httpClient
        )

        enqueueMeasurement(
            binaryMessages = listOf(1_000_000),
            textMessages = listOf(
                """{"TCPInfo":{"MinRTT":18000}}"""
            )
        )

        enqueueMeasurement(
            binaryMessages = listOf(500_000),
            textMessages = listOf(
                """{"TCPInfo":{"MinRTT":32000}}"""
            )
        )

        val first = async {
            concurrentClient.measure(downloadUrl())
        }

        val second = async {
            concurrentClient.measure(downloadUrl())
        }

        val results = listOf(
            first.await(),
            second.await()
        ).sortedBy { it.receivedBytes }

        Assert.assertEquals(
            500_000L,
            results[0].receivedBytes
        )

        Assert.assertEquals(
            1_000_000L,
            results[1].receivedBytes
        )

        Assert.assertEquals(
            32.0,
            requireNotNull(results[0].latencyMs),
            0.000001
        )

        Assert.assertEquals(
            18.0,
            requireNotNull(results[1].latencyMs),
            0.000001
        )

        Assert.assertTrue(
            results.all { it.downloadMbps > 0.0 }
        )

        Assert.assertEquals(2, mockWebServer.requestCount)
    }

    @Test
    fun clientCanBeReusedAfterNetworkFailure() = runBlocking {
        mockWebServer.enqueue(
            MockResponse()
                .setSocketPolicy(
                    SocketPolicy.DISCONNECT_AT_START
                )
        )

        val exception = Assert.assertThrows(
            IOException::class.java
        ) {
            runBlocking {
                downloadClient.measure(downloadUrl())
            }
        }

        Assert.assertEquals(
            "NDT7 download WebSocket failed",
            exception.message
        )

        enqueueMeasurement(
            binaryMessages = listOf(1_000_000),
            textMessages = listOf(
                """{"TCPInfo":{"MinRTT":18000}}"""
            )
        )

        val result =
            downloadClient.measure(downloadUrl())

        Assert.assertEquals(
            1_000_000L,
            result.receivedBytes
        )

        Assert.assertEquals(
            8.0,
            result.downloadMbps,
            0.000001
        )

        Assert.assertEquals(
            18.0,
            requireNotNull(result.latencyMs),
            0.000001
        )
    }

    private class TestMonotonicClock : MonotonicClock {

        private val callCount = AtomicInteger(0)

        override fun nowNanos(): Long {
            return callCount.getAndIncrement()
                .toLong() * 1_000_000_000L
        }
    }

    private companion object {
        const val SUBPROTOCOL =
            "net.measurementlab.ndt.v7"
    }
}