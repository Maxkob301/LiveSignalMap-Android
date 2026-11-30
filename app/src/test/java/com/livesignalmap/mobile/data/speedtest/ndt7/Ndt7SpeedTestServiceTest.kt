package com.livesignalmap.mobile.data.speedtest.ndt7

import com.livesignalmap.mobile.data.speedtest.ndt7.download.Ndt7DownloadClient
import com.livesignalmap.mobile.data.speedtest.ndt7.upload.Ndt7UploadClient
import com.livesignalmap.mobile.data.speedtest.ndt7.upload.Ndt7UploadSender
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import okio.ByteString
import okio.ByteString.Companion.toByteString
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

class Ndt7SpeedTestServiceTest {

    private lateinit var server: MockWebServer
    private lateinit var httpClient: OkHttpClient
    private lateinit var service: Ndt7SpeedTestService

    @Before
    fun setUp() {
        val certificate = HeldCertificate.Builder()
            .commonName("localhost")
            .addSubjectAlternativeName("localhost")
            .build()

        val serverCertificates =
            HandshakeCertificates.Builder()
                .heldCertificate(certificate)
                .build()

        val clientCertificates =
            HandshakeCertificates.Builder()
                .addTrustedCertificate(certificate.certificate)
                .build()

        server = MockWebServer()

        server.useHttps(
            serverCertificates.sslSocketFactory(),
            false
        )

        server.start()

        httpClient = OkHttpClient.Builder()
            .sslSocketFactory(
                clientCertificates.sslSocketFactory(),
                clientCertificates.trustManager
            )
            .build()

        service = createService()
    }

    @After
    fun tearDown() {
        httpClient.dispatcher.cancelAll()
        httpClient.connectionPool.evictAll()
        httpClient.dispatcher.executorService.shutdown()
        server.shutdown()
    }

    @Test
    fun successfulMeasurementReturnsCombinedResult() =
        runBlocking {
            enqueueLocateResponse()

            enqueueDownload(
                numBytes = 1_000_000,
                minRttMicros = 18_000L
            )

            enqueueUpload(
                numBytes = 500_000L,
                minRttMicros = 25_000L
            )

            val result = service.measure()

            assertEquals(
                8.0,
                result.downloadMbps,
                0.000001
            )

            assertEquals(
                4.0,
                result.uploadMbps,
                0.000001
            )

            assertEquals(
                18.0,
                result.latencyMs!!,
                0.000001
            )
        }

    @Test
    fun requestsAreExecutedInCorrectOrder() =
        runBlocking {
            enqueueLocateResponse()
            enqueueDownload()
            enqueueUpload()

            service.measure()

            assertRequestPaths(
                "/v2/nearest/ndt/ndt7",
                "/ndt/v7/download?access_token=server-1",
                "/ndt/v7/upload?access_token=server-1"
            )
        }

    @Test
    fun downloadLatencyIsUsedWhenUploadLatencyIsMissing() =
        runBlocking {
            enqueueLocateResponse()

            enqueueDownload(
                minRttMicros = 18_000L
            )

            enqueueUpload(
                minRttMicros = null
            )

            val result = service.measure()

            assertEquals(
                18.0,
                result.latencyMs!!,
                0.000001
            )
        }

    @Test
    fun uploadLatencyIsUsedWhenDownloadLatencyIsMissing() =
        runBlocking {
            enqueueLocateResponse()

            enqueueDownload(
                minRttMicros = null
            )

            enqueueUpload(
                minRttMicros = 22_000L
            )

            val result = service.measure()

            assertEquals(
                22.0,
                result.latencyMs!!,
                0.000001
            )
        }

    @Test
    fun missingLatencyInBothMeasurementsReturnsNull() =
        runBlocking {
            enqueueLocateResponse()

            enqueueDownload(
                minRttMicros = null
            )

            enqueueUpload(
                minRttMicros = null
            )

            val result = service.measure()

            assertNull(result.latencyMs)
        }

    @Test
    fun minimumUploadLatencyIsSelected() =
        runBlocking {
            enqueueLocateResponse()

            enqueueDownload(
                minRttMicros = 30_000L
            )

            enqueueUpload(
                minRttMicros = 12_000L
            )

            val result = service.measure()

            assertEquals(
                12.0,
                result.latencyMs!!,
                0.000001
            )
        }

    @Test
    fun locateFailureStopsMeasurement() =
        runBlocking {
            server.enqueue(
                MockResponse().setResponseCode(503)
            )

            val exception = expectIOException {
                service.measure()
            }

            assertTrue(
                exception.message.orEmpty().contains("503")
            )

            assertEquals(1, server.requestCount)
        }

    @Test
    fun downloadFailureTriggersFailover() =
        runBlocking {
            enqueueLocateResponse(serverCount = 2)

            server.enqueue(
                MockResponse().setResponseCode(503)
            )

            enqueueDownload(
                numBytes = 2_000_000
            )

            enqueueUpload(
                numBytes = 500_000L
            )

            val result = service.measure()

            assertEquals(
                16.0,
                result.downloadMbps,
                0.000001
            )

            assertEquals(
                4.0,
                result.uploadMbps,
                0.000001
            )

            assertRequestPaths(
                "/v2/nearest/ndt/ndt7",
                "/ndt/v7/download?access_token=server-1",
                "/ndt/v7/download?access_token=server-2",
                "/ndt/v7/upload?access_token=server-2"
            )
        }

    @Test
    fun uploadFailureRestartsMeasurementOnNextServer() =
        runBlocking {
            enqueueLocateResponse(serverCount = 2)

            enqueueDownload(
                numBytes = 1_000_000,
                minRttMicros = 5_000L
            )

            server.enqueue(
                MockResponse().setResponseCode(503)
            )

            enqueueDownload(
                numBytes = 2_000_000,
                minRttMicros = 30_000L
            )

            enqueueUpload(
                numBytes = 750_000L,
                minRttMicros = 25_000L
            )

            val result = service.measure()

            assertEquals(
                16.0,
                result.downloadMbps,
                0.000001
            )

            assertEquals(
                6.0,
                result.uploadMbps,
                0.000001
            )

            assertEquals(
                25.0,
                result.latencyMs!!,
                0.000001
            )

            assertRequestPaths(
                "/v2/nearest/ndt/ndt7",
                "/ndt/v7/download?access_token=server-1",
                "/ndt/v7/upload?access_token=server-1",
                "/ndt/v7/download?access_token=server-2",
                "/ndt/v7/upload?access_token=server-2"
            )
        }

    @Test
    fun allServersFailReturnsIOException() =
        runBlocking {
            enqueueLocateResponse(serverCount = 3)

            repeat(3) {
                server.enqueue(
                    MockResponse().setResponseCode(503)
                )
            }

            val exception = expectIOException {
                service.measure()
            }

            assertEquals(
                "NDT7 measurement failed on all attempted servers",
                exception.message
            )

            assertTrue(exception.cause is IOException)

            assertRequestPaths(
                "/v2/nearest/ndt/ndt7",
                "/ndt/v7/download?access_token=server-1",
                "/ndt/v7/download?access_token=server-2",
                "/ndt/v7/download?access_token=server-3"
            )
        }

    @Test
    fun serverAttemptLimitIsRespected() =
        runBlocking {
            val limitedService = createService(
                maxServerAttempts = 2
            )

            enqueueLocateResponse(serverCount = 4)

            repeat(2) {
                server.enqueue(
                    MockResponse().setResponseCode(503)
                )
            }

            expectIOException {
                limitedService.measure()
            }

            assertRequestPaths(
                "/v2/nearest/ndt/ndt7",
                "/ndt/v7/download?access_token=server-1",
                "/ndt/v7/download?access_token=server-2"
            )
        }

    @Test
    fun totalTimeoutStopsMeasurement() =
        runBlocking {
            val limitedService = createService(
                totalTimeoutMillis = 1_000L
            )

            server.enqueue(
                MockResponse()
                    .setSocketPolicy(SocketPolicy.NO_RESPONSE)
            )

            val exception = expectIOException {
                limitedService.measure()
            }

            assertEquals(
                "NDT7 speed test timed out",
                exception.message
            )
        }

    @Test
    fun cancellationDoesNotTriggerFailover() =
        runBlocking {
            enqueueLocateResponse(serverCount = 2)

            server.enqueue(
                MockResponse()
                    .setSocketPolicy(SocketPolicy.NO_RESPONSE)
            )

            val job = launch {
                service.measure()
            }

            try {
                withContext(Dispatchers.IO) {
                    val locateRequest = requireNotNull(
                        server.takeRequest(
                            3,
                            TimeUnit.SECONDS
                        )
                    )

                    val downloadRequest = requireNotNull(
                        server.takeRequest(
                            3,
                            TimeUnit.SECONDS
                        )
                    )

                    assertEquals(
                        "/v2/nearest/ndt/ndt7",
                        locateRequest.path
                    )

                    assertEquals(
                        "/ndt/v7/download?access_token=server-1",
                        downloadRequest.path
                    )
                }
            } finally {
                job.cancelAndJoin()
            }

            assertTrue(job.isCancelled)

            val unexpectedRequest =
                withContext(Dispatchers.IO) {
                    server.takeRequest(
                        500,
                        TimeUnit.MILLISECONDS
                    )
                }

            assertNull(unexpectedRequest)
            assertEquals(2, server.requestCount)
        }

    @Test
    fun invalidServerAttemptLimitIsRejected() {
        assertThrows(IllegalArgumentException::class.java) {
            createService(maxServerAttempts = 0)
        }
    }

    @Test
    fun invalidTotalTimeoutIsRejected() {
        assertThrows(IllegalArgumentException::class.java) {
            createService(totalTimeoutMillis = 0L)
        }
    }

    private suspend fun expectIOException(
        block: suspend () -> Unit
    ): IOException {
        try {
            block()
        } catch (e: IOException) {
            return e
        }

        throw AssertionError("Expected IOException")
    }

    private fun assertRequestPaths(
        vararg expectedPaths: String
    ) {
        for (expectedPath in expectedPaths) {
            val request = requireNotNull(
                server.takeRequest(3, TimeUnit.SECONDS)
            )

            assertEquals(
                expectedPath,
                request.path
            )
        }

        assertEquals(
            expectedPaths.size,
            server.requestCount
        )
    }

    private fun createService(
        maxServerAttempts: Int = 3,
        totalTimeoutMillis: Long = 15_000L
    ): Ndt7SpeedTestService {

        val locateClient = Ndt7LocateClient(
            httpClient = httpClient,
            locateUrl = server.url(
                "/v2/nearest/ndt/ndt7"
            ).newBuilder()
                .host("localhost")
                .build(),
            timeoutMillis = 3_000L
        )

        val downloadClient = Ndt7DownloadClient(
            httpClient = httpClient,
            clock = TestMonotonicClock(),
            connectionTimeoutMillis = 3_000L,
            measurementTimeoutMillis = 5_000L
        )

        val uploadClient = Ndt7UploadClient(
            httpClient = httpClient,
            sender = Ndt7UploadSender(
                durationMillis = 2_000L,
                payloadSizeBytes = 1024,
                maxQueueSizeBytes = 4096L
            ),
            connectionTimeoutMillis = 3_000L,
            measurementTimeoutMillis = 5_000L
        )

        return Ndt7SpeedTestService(
            locateClient = locateClient,
            downloadClient = downloadClient,
            uploadClient = uploadClient,
            maxServerAttempts = maxServerAttempts,
            totalTimeoutMillis = totalTimeoutMillis
        )
    }

    private fun enqueueLocateResponse(
        serverCount: Int = 1
    ) {
        val targets = (1..serverCount)
            .joinToString(",") { index ->

                val downloadUrl = webSocketUrl(
                    "/ndt/v7/download?access_token=server-$index"
                )

                val uploadUrl = webSocketUrl(
                    "/ndt/v7/upload?access_token=server-$index"
                )

                """
                {
                    "machine": "test-server-$index",
                    "urls": {
                        "wss:///ndt/v7/download": "$downloadUrl",
                        "wss:///ndt/v7/upload": "$uploadUrl"
                    }
                }
                """.trimIndent()
            }

        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .addHeader(
                    "Content-Type",
                    "application/json"
                )
                .setBody(
                    """{"results": [$targets]}"""
                )
        )
    }

    private fun enqueueDownload(
        numBytes: Int = 1_000_000,
        minRttMicros: Long? = 18_000L
    ) {
        enqueueWebSocket(
            object : WebSocketListener() {

                override fun onOpen(
                    webSocket: WebSocket,
                    response: Response
                ) {
                    webSocket.send(
                        ByteArray(numBytes).toByteString()
                    )

                    if (minRttMicros != null) {
                        webSocket.send(
                            """
                            {
                                "TCPInfo": {
                                    "MinRTT": $minRttMicros
                                }
                            }
                            """.trimIndent()
                        )
                    }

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

    private fun enqueueUpload(
        numBytes: Long = 500_000L,
        minRttMicros: Long? = 25_000L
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

                    val tcpInfo = if (minRttMicros != null) {
                        """, "TCPInfo": {"MinRTT": $minRttMicros}"""
                    } else {
                        ""
                    }

                    webSocket.send(
                        """
                        {
                            "AppInfo": {
                                "NumBytes": $numBytes,
                                "ElapsedTime": 1000000
                            }
                            $tcpInfo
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

    private fun webSocketUrl(path: String): String {
        return server.url(path)
            .newBuilder()
            .host("localhost")
            .build()
            .toString()
            .replaceFirst("https://", "wss://")
    }

    private class TestMonotonicClock : MonotonicClock {

        private val nanos = AtomicLong(0L)

        override fun nowNanos(): Long {
            return nanos.getAndAdd(1_000_000_000L)
        }
    }

    private companion object {
        const val SUBPROTOCOL =
            "net.measurementlab.ndt.v7"
    }
}