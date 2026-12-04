package com.livesignalmap.mobile.data.speedtest.ndt7.upload

import com.livesignalmap.mobile.data.network.FakeNetworkMonitor
import com.livesignalmap.mobile.data.speedtest.ndt7.Ndt7HttpClientFactory
import com.livesignalmap.mobile.data.speedtest.ndt7.Ndt7HttpException
import com.livesignalmap.mobile.domain.exception.NetworkChangedException
import com.livesignalmap.mobile.domain.model.NetworkState
import com.livesignalmap.mobile.domain.service.MeasurementNetworkGuard
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.ByteString
import okio.ByteString.Companion.toByteString
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.io.IOException
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.withContext
import okhttp3.mockwebserver.SocketPolicy
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import java.util.concurrent.atomic.AtomicBoolean
import java.util.logging.Handler
import java.util.logging.LogRecord
import java.util.logging.Logger


class Ndt7UploadMeasurementTest {

    private lateinit var server: MockWebServer
    private lateinit var httpClient: OkHttpClient
    private lateinit var uploadClient: Ndt7UploadClient

    @Test
    fun blockedWriterRecoversAtDeadlineAfterPeerClose() =
        withBlockedWriter { client, _ ->
            val result = client.measure(uploadUrl())

            assertEquals(2_000_000L, result.receivedBytes)
            assertEquals(1.6, result.uploadMbps, 0.000001)
        }

    @Test
    fun callerCancellationAfterPeerCloseIsNotRecovered() =
        withBlockedWriter { client, peerClose ->
            val upload = async { client.measure(uploadUrl()) }
            withTimeout(8_000L) { peerClose.await() }

            upload.cancelAndJoin()

            assertTrue(upload.isCancelled)
        }

    @Test
    fun parentDeadlineAfterPeerCloseIsNotRecovered() =
        withBlockedWriter { client, peerClose ->
            val result = withTimeoutOrNull(7_000L) { client.measure(uploadUrl()) }

            assertTrue(peerClose.isCompleted)
            assertNull(result)
        }

    @Test
    fun networkChangeAfterPeerCloseIsNotRecovered() =
        withBlockedWriter { client, peerClose ->
            val monitor = FakeNetworkMonitor()
            val guard = MeasurementNetworkGuard(monitor)
            val upload = async {
                runCatching {
                    guard.executeWhileStable(guard.captureInitialState()) {
                        client.measure(uploadUrl())
                    }
                }
            }
            withTimeout(8_000L) { peerClose.await() }
            monitor.updateState(NetworkState.DISCONNECTED)

            assertTrue(upload.await().exceptionOrNull() is NetworkChangedException)
        }

    private fun withBlockedWriter(
        check: suspend CoroutineScope.(Ndt7UploadClient, CompletableDeferred<Unit>) -> Unit
    ) {
        val peerClose = CompletableDeferred<Unit>()
        val releaseServerReader = CountDownLatch(1)
        val logger = Logger.getLogger("NDT7")
        val handler = object : Handler() {
            override fun publish(record: LogRecord) {
                if (record.message.startsWith("Upload onClosing: code=1000,")) {
                    peerClose.complete(Unit)
                }
            }

            override fun flush() = Unit
            override fun close() = Unit
        }
        val client = Ndt7HttpClientFactory.create()
        logger.addHandler(handler)

        try {
            enqueueWebSocket(object : WebSocketListener() {
                override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                    Thread.sleep(1500L)
                    webSocket.send(
                        """{"TCPInfo":{"BytesReceived":2000000,"ElapsedTime":10000000,"MinRTT":40000}}"""
                    )
                    webSocket.close(1000, null)
                    releaseServerReader.await(20, TimeUnit.SECONDS)
                }
            })
            runBlocking { check(Ndt7UploadClient(client), peerClose) }
        } finally {
            releaseServerReader.countDown()
            logger.removeHandler(handler)
            client.dispatcher.cancelAll()
            client.connectionPool.evictAll()
            client.dispatcher.executorService.shutdown()
        }
    }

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
    fun actualBinaryDataIsTransferred() = runBlocking {
        val reportedBytes = AtomicLong(0L)

        enqueueWebSocket(
            object : WebSocketListener() {

                private var receivedBytes = 0L
                private var measurementSent = false

                override fun onMessage(
                    webSocket: WebSocket,
                    bytes: ByteString
                ) {
                    if (measurementSent) return

                    receivedBytes += bytes.size.toLong()

                    if (receivedBytes >= 4096L) {
                        measurementSent = true

                        reportedBytes.set(receivedBytes)

                        webSocket.send(
                            measurementJson(
                                numBytes = receivedBytes,
                                elapsedTimeMicros = 1_000_000L
                            )
                        )

                        webSocket.close(1000, null)
                    }
                }

                override fun onClosing(
                    webSocket: WebSocket,
                    code: Int,
                    reason: String
                ) {
                    webSocket.close(code, null)
                }
            }
        )

        val result = uploadClient.measure(uploadUrl())

        assertEquals(4096L, reportedBytes.get())

        assertEquals(
            reportedBytes.get(),
            result.receivedBytes
        )

        assertEquals(
            0.032768,
            result.uploadMbps,
            0.000001
        )
    }

    @Test
    fun latestServerStatisticsAreUsed() = runBlocking {
        enqueueMeasurement(
            textMessages = listOf(
                measurementJson(
                    1_000_000L,
                    1_000_000L
                ),
                measurementJson(
                    3_000_000L,
                    2_000_000L
                )
            )
        )

        val result = uploadClient.measure(uploadUrl())

        assertEquals(
            3_000_000L,
            result.receivedBytes
        )

        assertEquals(
            2_000_000L,
            result.elapsedTimeMicros
        )

        assertEquals(
            12.0,
            result.uploadMbps,
            0.000001
        )
    }

    @Test
    fun uploadWithoutTcpStatisticsReturnsNullLatency() =
        runBlocking {
            enqueueMeasurement(
                textMessages = listOf(
                    measurementJson(
                        1_000_000L,
                        1_000_000L
                    )
                )
            )

            val result = uploadClient.measure(uploadUrl())

            assertNull(result.latencyMs)
        }

    @Test
    fun minimumLatencyIsSelectedFromMultipleMessages() =
        runBlocking {
            enqueueMeasurement(
                textMessages = listOf(
                    measurementJson(
                        1_000_000L,
                        1_000_000L,
                        24_000L
                    ),
                    measurementJson(
                        2_000_000L,
                        2_000_000L,
                        15_000L
                    ),
                    measurementJson(
                        3_000_000L,
                        3_000_000L,
                        19_000L
                    )
                )
            )

            val result = uploadClient.measure(uploadUrl())

            assertEquals(
                15.0,
                result.latencyMs!!,
                0.000001
            )
        }

    @Test
    fun malformedJsonThrowsException() {
        enqueueMeasurement(
            textMessages = listOf("{")
        )

        val exception = measureExpectingIOException()

        assertEquals(
            "Invalid NDT7 measurement message",
            exception.message
        )
    }

    @Test
    fun missingServerStatisticsThrowsException() {
        enqueueMeasurement(
            textMessages = emptyList()
        )

        val exception = measureExpectingIOException()

        assertEquals(
            "No upload data received by server",
            exception.message
        )
    }

    @Test
    fun unexpectedBinaryMessageThrowsException() {
        enqueueMeasurement(
            textMessages = emptyList(),
            sendUnexpectedBinary = true
        )

        val exception = measureExpectingIOException()

        assertEquals(
            "Unexpected binary message during upload",
            exception.message
        )
    }

    @Test
    fun unexpectedCloseCodeThrowsException() {
        enqueueMeasurement(
            textMessages = listOf(
                measurementJson(
                    1_000_000L,
                    1_000_000L
                )
            ),
            closeCode = 1011
        )

        val exception = measureExpectingIOException()

        assertEquals(
            "NDT7 upload closed unexpectedly",
            exception.message
        )
    }

    private fun measureExpectingIOException(): IOException {
        return assertThrows(IOException::class.java) {
            runBlocking {
                uploadClient.measure(uploadUrl())
            }
        }
    }

    @Test
    fun connectionTimeoutThrowsIOException() {
        server.enqueue(
            MockResponse()
                .setSocketPolicy(SocketPolicy.NO_RESPONSE)
        )

        val client = Ndt7UploadClient(
            httpClient = httpClient,
            connectionTimeoutMillis = 500L
        )

        val exception = assertThrows(IOException::class.java) {
            runBlocking {
                client.measure(uploadUrl())
            }
        }

        assertEquals(
            "NDT7 upload connection timed out",
            exception.message
        )
    }

    @Test
    fun measurementTimeoutThrowsIOException() {
        enqueueWebSocket(
            object : WebSocketListener() {

                override fun onMessage(
                    webSocket: WebSocket,
                    bytes: ByteString
                ) {
                    // Сервер принимает данные, но не завершает тест.
                }

                override fun onClosing(
                    webSocket: WebSocket,
                    code: Int,
                    reason: String
                ) {
                    webSocket.close(code, null)
                }
            }
        )

        val client = Ndt7UploadClient(
            httpClient = httpClient,
            sender = Ndt7UploadSender(
                durationMillis = 2_000L,
                payloadSizeBytes = 1024,
                maxQueueSizeBytes = 4096L
            ),
            connectionTimeoutMillis = 3_000L,
            measurementTimeoutMillis = 500L
        )

        val exception = assertThrows(IOException::class.java) {
            runBlocking {
                client.measure(uploadUrl())
            }
        }

        assertEquals(
            "NDT7 upload measurement timed out",
            exception.message
        )
    }

    @Test
    fun cancellationDuringConnectionReleasesNetworkCall() =
        runBlocking {
            server.enqueue(
                MockResponse()
                    .setSocketPolicy(SocketPolicy.NO_RESPONSE)
            )

            val dispatcherIdle = CountDownLatch(1)

            httpClient.dispatcher.idleCallback = Runnable {
                dispatcherIdle.countDown()
            }

            val job = launch {
                uploadClient.measure(uploadUrl())
            }

            try {
                val request = withContext(Dispatchers.IO) {
                    server.takeRequest(3, TimeUnit.SECONDS)
                }

                assertNotNull(request)

                job.cancelAndJoin()

                assertTrue(job.isCancelled)

                val released = withContext(Dispatchers.IO) {
                    dispatcherIdle.await(3, TimeUnit.SECONDS)
                }

                assertTrue(released)

                assertEquals(
                    0,
                    httpClient.dispatcher.runningCallsCount()
                )
            } finally {
                job.cancelAndJoin()
                httpClient.dispatcher.idleCallback = null
            }
        }

    @Test
    fun cancellationDuringUploadClosesWebSocket() =
        runBlocking {
            val dataReceived = CountDownLatch(1)
            val socketTerminated = CountDownLatch(1)

            enqueueWebSocket(
                object : WebSocketListener() {

                    override fun onMessage(
                        webSocket: WebSocket,
                        bytes: ByteString
                    ) {
                        dataReceived.countDown()
                    }

                    override fun onClosed(
                        webSocket: WebSocket,
                        code: Int,
                        reason: String
                    ) {
                        socketTerminated.countDown()
                    }

                    override fun onFailure(
                        webSocket: WebSocket,
                        t: Throwable,
                        response: Response?
                    ) {
                        socketTerminated.countDown()
                    }
                }
            )

            val job = launch {
                uploadClient.measure(uploadUrl())
            }

            try {
                val started = withContext(Dispatchers.IO) {
                    dataReceived.await(3, TimeUnit.SECONDS)
                }

                assertTrue(started)

                job.cancelAndJoin()

                assertTrue(job.isCancelled)

                val terminated = withContext(Dispatchers.IO) {
                    socketTerminated.await(3, TimeUnit.SECONDS)
                }

                assertTrue(terminated)
            } finally {
                job.cancelAndJoin()
            }
        }

    @Test
    fun earlyServerCompletionReturnsValidResult() =
        runBlocking {
            val client = Ndt7UploadClient(
                httpClient = httpClient,
                sender = Ndt7UploadSender(
                    durationMillis = 10_000L,
                    payloadSizeBytes = 1024,
                    maxQueueSizeBytes = 4096L
                ),
                connectionTimeoutMillis = 3_000L,
                measurementTimeoutMillis = 5_000L
            )

            enqueueMeasurement(
                textMessages = listOf(
                    measurementJson(
                        500_000L,
                        500_000L,
                        12_000L
                    )
                )
            )

            val result = client.measure(uploadUrl())

            assertEquals(
                8.0,
                result.uploadMbps,
                0.000001
            )

            assertEquals(
                12.0,
                result.latencyMs!!,
                0.000001
            )

            assertEquals(
                500_000L,
                result.receivedBytes
            )
        }

    @Test
    fun clientInitiatedCompletionReturnsValidResult() =
        runBlocking {
            val receivedBytes = AtomicLong(0L)
            val receivedMessages = AtomicInteger(0)
            val clientCloseReceived = CountDownLatch(1)

            enqueueWebSocket(
                object : WebSocketListener() {

                    override fun onMessage(
                        webSocket: WebSocket,
                        bytes: ByteString
                    ) {
                        receivedBytes.addAndGet(
                            bytes.size.toLong()
                        )

                        receivedMessages.incrementAndGet()

                        webSocket.send(
                            measurementJson(
                                numBytes = receivedBytes.get(),
                                elapsedTimeMicros = 1_000_000L,
                                minRttMicros = 20_000L
                            )
                        )
                    }

                    override fun onClosing(
                        webSocket: WebSocket,
                        code: Int,
                        reason: String
                    ) {
                        clientCloseReceived.countDown()
                        webSocket.close(code, null)
                    }
                }
            )

            val client = Ndt7UploadClient(
                httpClient = httpClient,
                sender = Ndt7UploadSender(
                    durationMillis = 300L,
                    payloadSizeBytes = 1024,
                    maxQueueSizeBytes = 4096L
                ),
                connectionTimeoutMillis = 3_000L,
                measurementTimeoutMillis = 5_000L
            )

            val result = client.measure(uploadUrl())

            assertTrue(receivedMessages.get() > 0)

            assertEquals(
                0L,
                clientCloseReceived.count
            )

            assertEquals(
                receivedBytes.get(),
                result.receivedBytes
            )

            assertEquals(
                receivedBytes.get().toDouble() * 8.0 /
                        1_000_000.0,
                result.uploadMbps,
                0.000001
            )
        }

    @Test
    fun repeatedMeasurementsDoNotShareState() =
        runBlocking {
            enqueueMeasurement(
                textMessages = listOf(
                    measurementJson(
                        1_000_000L,
                        1_000_000L,
                        10_000L
                    )
                )
            )

            enqueueMeasurement(
                textMessages = listOf(
                    measurementJson(
                        500_000L,
                        1_000_000L,
                        30_000L
                    )
                )
            )

            val firstResult = uploadClient.measure(uploadUrl())
            val secondResult = uploadClient.measure(uploadUrl())

            assertEquals(
                8.0,
                firstResult.uploadMbps,
                0.000001
            )

            assertEquals(
                4.0,
                secondResult.uploadMbps,
                0.000001
            )

            assertEquals(
                10.0,
                firstResult.latencyMs!!,
                0.000001
            )

            assertEquals(
                30.0,
                secondResult.latencyMs!!,
                0.000001
            )

            assertEquals(
                500_000L,
                secondResult.receivedBytes
            )
        }

    @Test
    fun concurrentMeasurementsDoNotShareState() =
        runBlocking {
            val bothConnectionsOpened = CountDownLatch(2)

            fun enqueueConcurrentMeasurement(
                numBytes: Long,
                minRttMicros: Long
            ) {
                enqueueWebSocket(
                    object : WebSocketListener() {

                        private var measurementSent = false

                        override fun onOpen(
                            webSocket: WebSocket,
                            response: Response
                        ) {
                            bothConnectionsOpened.countDown()
                        }

                        override fun onMessage(
                            webSocket: WebSocket,
                            bytes: ByteString
                        ) {
                            if (measurementSent) return

                            measurementSent = true

                            val bothOpened =
                                bothConnectionsOpened.await(
                                    3,
                                    TimeUnit.SECONDS
                                )

                            if (!bothOpened) {
                                webSocket.close(1011, null)
                                return
                            }

                            webSocket.send(
                                measurementJson(
                                    numBytes,
                                    1_000_000L,
                                    minRttMicros
                                )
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
                )
            }

            enqueueConcurrentMeasurement(
                1_000_000L,
                12_000L
            )

            enqueueConcurrentMeasurement(
                3_000_000L,
                28_000L
            )

            val first = async {
                uploadClient.measure(uploadUrl())
            }

            val second = async {
                uploadClient.measure(uploadUrl())
            }

            val results = listOf(
                first.await(),
                second.await()
            ).sortedBy {
                it.receivedBytes
            }

            assertEquals(
                8.0,
                results[0].uploadMbps,
                0.000001
            )

            assertEquals(
                24.0,
                results[1].uploadMbps,
                0.000001
            )

            assertEquals(
                12.0,
                results[0].latencyMs!!,
                0.000001
            )

            assertEquals(
                28.0,
                results[1].latencyMs!!,
                0.000001
            )
        }
    @Test
    fun clientCanBeReusedAfterNetworkFailure() =
        runBlocking {
            server.enqueue(
                MockResponse()
                    .setResponseCode(503)
            )

            try {
                uploadClient.measure(uploadUrl())
                fail("Expected IOException")
            } catch (e: IOException) {
                assertEquals(
                    "NDT7 upload WebSocket failed: HTTP 503",
                    e.message
                )

                assertEquals("ProtocolException", (e as Ndt7HttpException).originalErrorType)
                assertNull(e.cause)
            }

            enqueueMeasurement(
                textMessages = listOf(
                    measurementJson(
                        2_000_000L,
                        1_000_000L,
                        25_000L
                    )
                )
            )

            val result = uploadClient.measure(uploadUrl())

            assertEquals(
                16.0,
                result.uploadMbps,
                0.000001
            )

            assertEquals(
                25.0,
                result.latencyMs!!,
                0.000001
            )
        }
    @Test
    fun completesUploadUsingTcpInfoWithoutAppInfo() = runBlocking {
        val statistics = """
        {
            "TCPInfo": {
                "BytesReceived": 6278962,
                "ElapsedTime": 10000611,
                "MinRTT": 53148
            }
        }
    """.trimIndent()

        val measurementSent = AtomicBoolean(false)

        server.enqueue(
            MockResponse().withWebSocketUpgrade(
                object : WebSocketListener() {

                    override fun onMessage(
                        webSocket: WebSocket,
                        bytes: ByteString
                    ) {
                        if (measurementSent.compareAndSet(false, true)) {
                            webSocket.send(statistics)
                            webSocket.close(1000, null)
                        }
                    }
                }
            ).setHeader(
                "Sec-WebSocket-Protocol",
                "net.measurementlab.ndt.v7"
            )
        )

        val client = Ndt7UploadClient(
            httpClient = OkHttpClient()
        )

        val result = client.measure(
            server.url("/ndt/v7/upload").toString()
        )

        assertTrue(measurementSent.get())

        assertEquals(5.0228627, result.uploadMbps, 0.0001)
        assertEquals(53.148, requireNotNull(result.latencyMs), 0.001)
        assertEquals(6278962L, result.receivedBytes)
        assertEquals(10000611L, result.elapsedTimeMicros)
    }

    private fun enqueueMeasurement(
        textMessages: List<String>,
        closeCode: Int = 1000,
        sendUnexpectedBinary: Boolean = false
    ) {
        enqueueWebSocket(
            object : WebSocketListener() {

                private var measurementSent = false

                override fun onMessage(
                    webSocket: WebSocket,
                    bytes: ByteString
                ) {
                    if (measurementSent) return

                    measurementSent = true

                    if (sendUnexpectedBinary) {
                        webSocket.send(
                            ByteArray(1024).toByteString()
                        )
                    }

                    textMessages.forEach {
                        webSocket.send(it)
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
        )
    }

    private fun enqueueWebSocket(
        listener: WebSocketListener
    ) {
        server.enqueue(
            MockResponse()
                .withWebSocketUpgrade(listener)
                .addHeader(
                    "Sec-WebSocket-Protocol",
                    SUBPROTOCOL
                )
        )
    }

    private fun measurementJson(
        numBytes: Long,
        elapsedTimeMicros: Long,
        minRttMicros: Long? = null
    ): String {
        val tcpInfo = if (minRttMicros != null) {
            """, "TCPInfo": {"MinRTT": $minRttMicros}"""
        } else {
            ""
        }

        return """
            {
                "AppInfo": {
                    "NumBytes": $numBytes,
                    "ElapsedTime": $elapsedTimeMicros
                }
                $tcpInfo
            }
        """.trimIndent()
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
