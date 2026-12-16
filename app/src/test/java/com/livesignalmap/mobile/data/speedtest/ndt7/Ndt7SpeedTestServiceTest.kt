package com.livesignalmap.mobile.data.speedtest.ndt7

import com.livesignalmap.mobile.data.MLabMeasurementQuota
import com.livesignalmap.mobile.data.speedtest.ndt7.download.Ndt7DownloadClient
import com.livesignalmap.mobile.data.speedtest.ndt7.upload.Ndt7UploadClient
import com.livesignalmap.mobile.data.speedtest.ndt7.upload.Ndt7UploadSender
import com.livesignalmap.mobile.domain.exception.MeasurementRateLimitedException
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
import okhttp3.mockwebserver.QueueDispatcher
import okhttp3.mockwebserver.RecordedRequest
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
import java.time.Duration
import java.time.Instant
import java.util.Base64
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

class Ndt7SpeedTestServiceTest {

    private lateinit var server: MockWebServer
    private lateinit var httpClient: OkHttpClient
    private lateinit var service: Ndt7SpeedTestService
    private var transferHost = "localhost"
    private val now = AtomicReference(Instant.ofEpochSecond(1_800_000_000))

    @Before
    fun setUp() {
        val certificate = HeldCertificate.Builder()
            .commonName("localhost")
            .addSubjectAlternativeName("localhost")
            .addSubjectAlternativeName("127.0.0.1")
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

        httpClient = Ndt7HttpClientFactory.create().newBuilder()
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
    fun nextMeasurementSucceedsWhenPreviousLocateConnectionCanNoLongerCarryTraffic() = runBlocking {
        transferHost = "127.0.0.1"
        server.dispatcher = object : QueueDispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                if (request.path == LOCATE_PATH && request.sequenceNumber > 0) {
                    // Имитируем потерю трафика по старому TCP-соединению после смены сети.
                    return MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE)
                }
                return super.dispatch(request)
            }
        }

        repeat(2) {
            enqueueLocateResponse()
            enqueueDownload()
            enqueueUpload()
            assertEquals(8.0, service.measure().downloadMbps, 0.000001)
        }

        assertRequestPaths(
            LOCATE_PATH, downloadPath("server-1"), uploadPath("server-1"),
            LOCATE_PATH, downloadPath("server-1"), uploadPath("server-1")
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
            var additionalDownloads = 0
            val service = createService(reserveAdditionalDownload = { additionalDownloads++ })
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
            assertEquals(1, additionalDownloads)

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
    fun exhaustedQuotaStopsFailoverBeforeOpeningAnotherDownload() = runBlocking {
        enqueueLocateResponse(serverCount = 2)
        server.enqueue(MockResponse().setResponseCode(503))
        val quota = MLabMeasurementQuota(elapsedMillis = { 0L })
        repeat(39) { quota.reserve() }
        val service = createService(reserveAdditionalDownload = quota::reserve)

        val exception = runCatching { quota.measure(service::measure) }.exceptionOrNull()
        assertTrue(exception is MLabMeasurementQuota.Exhausted)
        assertRequestPaths(LOCATE_PATH, downloadPath("server-1"))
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

    @Test
    fun unexpiredJwtUrlsAreUsedUnchanged() = runBlocking {
        val token = expiringAt(now.get().epochSecond + 60)
        enqueueLocateTargets(Target(1, token, token))
        enqueueDownload()
        enqueueUpload()

        service.measure()

        assertRequestPaths(LOCATE_PATH, downloadPath(token), uploadPath(token))
    }

    @Test
    fun expiredDownloadUrlIsRefreshedBeforeConnecting() = runBlocking {
        enqueueLocateTargets(Target(1, downloadToken = expiringAt(now.get().epochSecond)))
        enqueueLocateTargets(Target(1, "fresh-download", "fresh-upload"))
        enqueueDownload()
        enqueueUpload()

        createService(maxServerAttempts = 1).measure()

        assertRequestPaths(LOCATE_PATH, LOCATE_PATH, downloadPath("fresh-download"), uploadPath("fresh-upload"))
    }

    @Test
    fun uploadExpiryIsCheckedAfterDownloadAndKeepsTheSameMachine() = runBlocking {
        val expiresAt = now.get().plusSeconds(1)
        enqueueLocateTargets(Target(1, uploadToken = expiringAt(expiresAt.epochSecond)))
        enqueueDownload(onOpen = { now.set(expiresAt) })
        enqueueLocateTargets(Target(2), Target(1, uploadToken = "fresh-upload"))
        enqueueUpload()

        val result = createService(maxServerAttempts = 1).measure()

        assertEquals(8.0, result.downloadMbps, 0.000001)
        assertRequestPaths(LOCATE_PATH, downloadPath("server-1"), LOCATE_PATH, uploadPath("fresh-upload"))
    }

    @Test
    fun missingOrInvalidExpDoesNotBlockWebSocketConnections() = runBlocking {
        val missing = jwt("""{"sub":"test"}""")
        val invalid = jwt("""{"exp":"0"}""")
        enqueueLocateTargets(Target(1, missing, invalid))
        enqueueDownload()
        enqueueUpload()

        service.measure()

        assertRequestPaths(LOCATE_PATH, downloadPath(missing), uploadPath(invalid))
    }

    @Test
    fun unreadableJwtPayloadDoesNotBlockWebSocketConnections() = runBlocking {
        val malformed = jwt("{")
        enqueueLocateTargets(Target(1, malformed, malformed))
        enqueueDownload()
        enqueueUpload()

        service.measure()

        assertRequestPaths(LOCATE_PATH, downloadPath(malformed), uploadPath(malformed))
    }

    @Test
    fun download401RefreshesUrlsAndRetriesWithFreshToken() = runBlocking {
        enqueueLocateResponse()
        server.enqueue(MockResponse().setResponseCode(401))
        enqueueLocateTargets(Target(1, "fresh-download", "fresh-upload"))
        enqueueDownload()
        enqueueUpload()

        service.measure()

        assertRequestPaths(
            LOCATE_PATH, downloadPath("server-1"), LOCATE_PATH,
            downloadPath("fresh-download"), uploadPath("fresh-upload")
        )
    }

    @Test
    fun upload401RefreshesUrlsWithoutRepeatingDownloadOnSameMachine() = runBlocking {
        val service = createService(reserveAdditionalDownload = { error("Unexpected extra download") })
        enqueueLocateResponse()
        enqueueDownload()
        server.enqueue(MockResponse().setResponseCode(401))
        enqueueLocateTargets(Target(2), Target(1, uploadToken = "fresh-upload"))
        enqueueUpload()

        val result = service.measure()

        assertEquals(8.0, result.downloadMbps, 0.000001)
        assertRequestPaths(
            LOCATE_PATH, downloadPath("server-1"), uploadPath("server-1"),
            LOCATE_PATH, uploadPath("fresh-upload")
        )
    }

    @Test
    fun second401EndsMeasurementWithoutTryingAnotherServer() = runBlocking {
        enqueueLocateResponse()
        server.enqueue(MockResponse().setResponseCode(401))
        enqueueLocateTargets(Target(1, downloadToken = "fresh-download"), Target(2))
        server.enqueue(MockResponse().setResponseCode(401))

        val error = expectIOException { service.measure() } as Ndt7HttpException

        assertEquals(401, error.statusCode)
        assertRequestPaths(LOCATE_PATH, downloadPath("server-1"), LOCATE_PATH, downloadPath("fresh-download"))
    }

    @Test
    fun missingMachineAfterRefreshStartsNewPairAndDiscardsOldDownload() = runBlocking {
        enqueueLocateResponse()
        enqueueDownload(numBytes = 1_000_000, minRttMicros = 5_000)
        server.enqueue(MockResponse().setResponseCode(401))
        enqueueLocateTargets(Target(2))
        enqueueDownload(numBytes = 2_000_000, minRttMicros = 30_000)
        enqueueUpload(numBytes = 750_000, minRttMicros = 25_000)

        val result = service.measure()

        assertEquals(16.0, result.downloadMbps, 0.000001)
        assertEquals(6.0, result.uploadMbps, 0.000001)
        assertEquals(25.0, result.latencyMs!!, 0.000001)
        assertRequestPaths(
            LOCATE_PATH, downloadPath("server-1"), uploadPath("server-1"),
            LOCATE_PATH, downloadPath("server-2"), uploadPath("server-2")
        )
    }

    @Test
    fun missingMachineAfterRefreshCannotResetAttemptLimit() = runBlocking {
        enqueueLocateResponse()
        enqueueDownload()
        server.enqueue(MockResponse().setResponseCode(401))
        enqueueLocateTargets(Target(2))

        expectIOException { createService(maxServerAttempts = 1).measure() }

        assertRequestPaths(LOCATE_PATH, downloadPath("server-1"), uploadPath("server-1"), LOCATE_PATH)
    }

    @Test
    fun refreshedExpiredUrlDoesNotTriggerAnotherLocate() = runBlocking {
        val expired = expiringAt(now.get().epochSecond)
        enqueueLocateTargets(Target(1, downloadToken = expired))
        enqueueLocateTargets(Target(1, downloadToken = expired))

        expectIOException { service.measure() }

        assertRequestPaths(LOCATE_PATH, LOCATE_PATH)
    }

    @Test
    fun locateRefresh503WithZeroRetryAfterIsNotRetriedByHttpClient() = runBlocking {
        enqueueLocateResponse()
        server.enqueue(MockResponse().setResponseCode(401))
        server.enqueue(MockResponse().setResponseCode(503).addHeader("Retry-After", "0"))
        enqueueLocateResponse()

        val error = expectIOException { service.measure() } as Ndt7HttpException

        assertEquals(503, error.statusCode)
        assertRequestPaths(LOCATE_PATH, downloadPath("server-1"), LOCATE_PATH)
    }

    @Test
    fun upload429AbortsCycleAndBlocksNewMeasurementsUntilRetryAfter() = runBlocking {
        enqueueLocateResponse(serverCount = 2)
        enqueueDownload()
        server.enqueue(MockResponse().setResponseCode(429).addHeader("Retry-After", "30"))

        val error = expectIOException { service.measure() } as MeasurementRateLimitedException
        assertEquals(429, (error.cause as Ndt7HttpException).statusCode)
        assertEquals(Duration.ofSeconds(30), error.retryAfter)
        assertRequestPaths(LOCATE_PATH, downloadPath("server-1"), uploadPath("server-1"))

        now.updateAndGet { it.plusMillis(29_750) }
        val blocked = expectIOException { service.measure() } as MeasurementRateLimitedException
        assertEquals(Duration.ofMillis(250), blocked.retryAfter)
        assertEquals(3, server.requestCount)

        now.updateAndGet { it.plusMillis(250) }
        enqueueLocateResponse()
        enqueueDownload()
        enqueueUpload()
        service.measure()
        assertEquals(6, server.requestCount)
        assertEquals(LOCATE_PATH, server.takeRequest(3, TimeUnit.SECONDS)?.path)
    }

    @Test
    fun refreshedLocate429HonorsHttpDateWithoutIssuingAnotherRequest() = runBlocking {
        now.set(Instant.parse("2026-12-04T09:00:00Z"))
        enqueueLocateResponse()
        server.enqueue(MockResponse().setResponseCode(401))
        server.enqueue(
            MockResponse().setResponseCode(429).addHeader("Retry-After", "Fri, 04 Dec 2026 09:00:30 GMT")
        )

        val error = expectIOException { service.measure() } as MeasurementRateLimitedException
        assertEquals(429, (error.cause as Ndt7HttpException).statusCode)
        assertEquals(Duration.ofSeconds(30), error.retryAfter)
        val blocked = expectIOException { service.measure() } as MeasurementRateLimitedException
        assertEquals(Duration.ofSeconds(30), blocked.retryAfter)
        assertRequestPaths(LOCATE_PATH, downloadPath("server-1"), LOCATE_PATH)
    }

    @Test
    fun download429WithoutRetryAfterStopsCycleWithoutFailover() = runBlocking {
        enqueueLocateResponse(serverCount = 2)
        server.enqueue(MockResponse().setResponseCode(429))

        val error = expectIOException { service.measure() } as MeasurementRateLimitedException

        assertEquals(429, (error.cause as Ndt7HttpException).statusCode)
        assertNull(error.retryAfter)
        assertRequestPaths(LOCATE_PATH, downloadPath("server-1"))
    }

    @Test
    fun totalTimeoutAlsoBoundsLocateRefresh() = runBlocking {
        enqueueLocateTargets(Target(1, downloadToken = expiringAt(now.get().epochSecond)))
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))

        val error = expectIOException { createService(totalTimeoutMillis = 2_000L).measure() }

        assertEquals("NDT7 speed test timed out", error.message)
        assertRequestPaths(LOCATE_PATH, LOCATE_PATH)
    }

    @Test
    fun cancellationDuringLocateRefreshStopsMeasurement() = runBlocking {
        enqueueLocateTargets(Target(1, downloadToken = expiringAt(now.get().epochSecond)))
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))

        val job = launch { service.measure() }
        try {
            withContext(Dispatchers.IO) {
                assertRequestPaths(LOCATE_PATH, LOCATE_PATH)
            }
        } finally {
            job.cancelAndJoin()
        }

        assertTrue(job.isCancelled)
        assertEquals(2, server.requestCount)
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
        totalTimeoutMillis: Long = 15_000L,
        reserveAdditionalDownload: suspend () -> Unit = {}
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
            totalTimeoutMillis = totalTimeoutMillis,
            now = now::get,
            reserveAdditionalDownload = reserveAdditionalDownload
        )
    }

    private fun enqueueLocateResponse(
        serverCount: Int = 1
    ) {
        enqueueLocateTargets(*(1..serverCount).map { Target(it) }.toTypedArray())
    }

    private fun enqueueLocateTargets(vararg servers: Target) {
        val targets = servers.joinToString(",") { target ->
            val downloadUrl = webSocketUrl(downloadPath(target.downloadToken))
            val uploadUrl = webSocketUrl(uploadPath(target.uploadToken))

            """
                {
                    "machine": "test-server-${target.machine}",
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
        minRttMicros: Long? = 18_000L,
        onOpen: () -> Unit = {}
    ) {
        enqueueWebSocket(
            object : WebSocketListener() {

                override fun onOpen(
                    webSocket: WebSocket,
                    response: Response
                ) {
                    onOpen()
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
            .host(transferHost)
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

    private class Target(
        val machine: Int,
        val downloadToken: String = "server-$machine",
        val uploadToken: String = "server-$machine"
    )

    private fun expiringAt(epochSecond: Long): String = jwt("""{"exp":$epochSecond}""")

    private fun jwt(payload: String): String {
        val encoder = Base64.getUrlEncoder().withoutPadding()
        val header = encoder.encodeToString("""{"alg":"HS256","typ":"JWT"}""".toByteArray())
        val claims = encoder.encodeToString(payload.toByteArray())
        return "$header.$claims.test"
    }

    private fun downloadPath(token: String) = "/ndt/v7/download?access_token=$token"

    private fun uploadPath(token: String) = "/ndt/v7/upload?access_token=$token"

    private companion object {
        const val LOCATE_PATH = "/v2/nearest/ndt/ndt7"
        const val SUBPROTOCOL =
            "net.measurementlab.ndt.v7"
    }
}
