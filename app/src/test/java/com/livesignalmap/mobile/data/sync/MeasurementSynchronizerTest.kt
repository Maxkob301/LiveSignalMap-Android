package com.livesignalmap.mobile.data.sync

import com.google.gson.GsonBuilder
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.livesignalmap.mobile.data.local.dao.MeasurementSyncDao
import com.livesignalmap.mobile.data.local.entity.MeasurementEntity
import com.livesignalmap.mobile.data.model.MeasurementReceiptDto
import com.livesignalmap.mobile.data.model.MobileMeasurementRequestDto
import com.livesignalmap.mobile.data.model.WifiMeasurementRequestDto
import com.livesignalmap.mobile.data.network.MeasurementApi
import com.livesignalmap.mobile.data.network.ApiService
import com.livesignalmap.mobile.data.AppMode
import com.livesignalmap.mobile.data.AppModeStore
import com.livesignalmap.mobile.data.MLabMeasurementQuota
import com.livesignalmap.mobile.data.speedtest.ndt7.Ndt7HttpClientFactory
import com.livesignalmap.mobile.data.speedtest.ndt7.Ndt7LocateClient
import com.livesignalmap.mobile.domain.model.CampusLocationStatus
import com.livesignalmap.mobile.domain.model.MeasurementMappingStatus
import com.livesignalmap.mobile.domain.model.MeasurementSyncFailure
import com.livesignalmap.mobile.domain.model.MeasurementSyncStatus
import com.livesignalmap.mobile.domain.model.MeasurementSyncStatus.*
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import com.livesignalmap.mobile.data.network.newMeasurementHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import retrofit2.Response
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import java.net.InetAddress
import java.io.IOException
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.UUID
import java.util.concurrent.TimeUnit

class MeasurementSynchronizerTest {
    @get:Rule val folder = TemporaryFolder()

    private val server = MockWebServer()
    private val dao = Queue()
    private val clockStart = Instant.parse("2026-01-02T03:04:05.123Z").toEpochMilli()
    private var now = clockStart
    private lateinit var sender: MeasurementSender
    private lateinit var api: MeasurementApi
    private lateinit var quotaFile: SyncStateFile
    private lateinit var quota: MeasurementServerQuota
    private lateinit var sync: MeasurementSynchronizer

    @Before
    fun setUp() {
        // После обрыва OkHttp откладывает неудачный маршрут. У тестового сервера только один адрес.
        val host = "127.0.0.1"
        server.start(InetAddress.getByName(host), 0)
        api = Retrofit.Builder().baseUrl("http://$host:${server.port}/")
                .client(newMeasurementHttpClient().newBuilder().callTimeout(3, TimeUnit.SECONDS).build())
                .addConverterFactory(GsonConverterFactory.create(GsonBuilder().serializeNulls().create()))
                .build().create(MeasurementApi::class.java)
        sender = MeasurementSender(api) { INSTALLATION_ID }
        quotaFile = SyncStateFile(folder.root.resolve("quota"))
        quota = MeasurementServerQuota(quotaFile::read, quotaFile::write)
        sync = newSynchronizer()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun sendsWifiAndMobileWithoutUnrelatedMetadata() = runBlocking {
        val wifi = add(1)
        val mobile = add(2, mobile = true)
        server.enqueue(receipt(wifi, 201, null))
        server.enqueue(receipt(mobile, 200, mobile.auditoriumId))

        assertNull(sync.drain())
        val (wifiUrl, wifiBody) = readRequest()
        assertEquals("/api/v2/measurements/wifi", wifiUrl)
        assertEquals(
            setOf("clientMeasurementId", "measuredAt", "downloadSpeed", "uploadSpeed", "latencyMs", "bssid", "rssi"),
            wifiBody.keySet()
        )
        assertEquals(wifi.id, wifiBody.get("clientMeasurementId").asString)
        assertEquals(Instant.ofEpochMilli(wifi.createdAt).toString(), wifiBody.get("measuredAt").asString)
        assertEquals(wifi.downloadSpeed, wifiBody.get("downloadSpeed").asDouble, 0.0)
        assertEquals(wifi.uploadSpeed, wifiBody.get("uploadSpeed").asDouble, 0.0)
        assertTrue(wifiBody.get("latencyMs").isJsonNull)
        assertEquals(MeasurementMappingStatus.UNMAPPED, dao[wifi].serverMappingStatus)

        val (mobileUrl, mobileBody) = readRequest()
        assertEquals("/api/v2/measurements/mobile", mobileUrl)
        assertEquals(
            setOf("clientMeasurementId", "measuredAt", "downloadSpeed", "uploadSpeed", "latencyMs", "operator", "auditoriumId"),
            mobileBody.keySet()
        )
        assertEquals(mobile.latencyMs!!, mobileBody.get("latencyMs").asDouble, 0.0)
        assertEquals(mobile.auditoriumId, mobileBody.get("auditoriumId").asLong)
        assertEquals(SYNCED, dao[wifi].syncStatus)
        assertEquals(SYNCED, dao[mobile].syncStatus)
        assertEquals(MeasurementMappingStatus.MAPPED, dao[mobile].serverMappingStatus)
    }

    @Test
    fun rejectsMismatchedUuidMappingAndMalformedSuccess() = runBlocking {
        val wrongId = add(1)
        val wrongMapping = add(2)
        val wrongRoom = add(3, mobile = true)
        val wrongType = add(4)
        val truncated = add(5)
        val missing = add(6)
        server.enqueue(receipt(wrongId.copy(id = UUID(0, 100).toString()), 200, null))
        server.enqueue(response(201, receiptJson(wrongMapping, null).replace("UNMAPPED", "MAPPED")))
        server.enqueue(receipt(wrongRoom, 201, 88))
        server.enqueue(response(201, receiptJson(wrongType, null).replace("\"id\":12", "\"id\":12.5")))
        server.enqueue(response(201, "{broken"))
        server.enqueue(response(204, ""))

        sync.drain()
        for (row in listOf(wrongId, wrongMapping, wrongRoom, wrongType, truncated, missing)) {
            assertEquals(PENDING, dao[row].syncStatus)
            assertEquals(MeasurementSyncFailure.INVALID_RECEIPT, dao[row].syncFailure)
        }
    }

    @Test
    fun rejectsPermanentCodesAndContinuesWithOtherRows() = runBlocking {
        val cases = listOf(
            400 to MeasurementSyncFailure.INVALID_MEASUREMENT,
            409 to MeasurementSyncFailure.ID_CONFLICT,
            422 to MeasurementSyncFailure.AUDITORIUM_NOT_FOUND,
            401 to MeasurementSyncFailure.AUTHORIZATION,
            403 to MeasurementSyncFailure.AUTHORIZATION,
            404 to MeasurementSyncFailure.ENDPOINT_UNAVAILABLE
        )
        val rows = cases.mapIndexed { i, _ -> add(i + 1) }
        val accepted = add(rows.size + 1)
        cases.forEach { (code, _) -> server.enqueue(response(code)) }
        server.enqueue(receipt(accepted, 201, null))

        assertNull(sync.drain())
        cases.zip(rows).forEach { (case, row) ->
            assertEquals(FAILED, dao[row].syncStatus)
            assertEquals(case.second, dao[row].syncFailure)
            assertFalse(sync.requeue(row.id, case.second))
        }
        assertEquals(SYNCED, dao[accepted].syncStatus)
    }

    @Test
    fun honorsBothRetryAfterFormatsAndResumesFromPersistedDeadline() = runBlocking {
        val first = add(1)
        val second = add(2)
        val headerDate = Instant.ofEpochMilli(now + 180_000).atZone(ZoneOffset.UTC)
            .format(DateTimeFormatter.RFC_1123_DATE_TIME)
        server.enqueue(response(429).setHeader("Retry-After", "90"))
        server.enqueue(response(503).setHeader("Retry-After", headerDate))

        assertEquals(clockStart + 90_000, sync.drain())
        assertEquals(clockStart + 90_000, dao[first].nextSyncAttemptAt)
        assertEquals(clockStart + 179_877, dao[second].nextSyncAttemptAt)
        val firstBody = readRequest().second
        val secondBody = readRequest().second

        now += 89_999
        val resumed = newSynchronizer()
        resumed.drain()
        assertEquals(2, server.requestCount)
        now += 1
        server.enqueue(receipt(first, 200, null))
        assertEquals(dao[second].nextSyncAttemptAt, resumed.drain())
        assertEquals(firstBody, readRequest().second)
        now = dao[second].nextSyncAttemptAt
        server.enqueue(receipt(second, 201, null))
        assertNull(resumed.drain())
        assertEquals(secondBody, readRequest().second)
    }

    @Test
    fun retryAfterZeroDoesNotBypassThePersistentBackoff() = runBlocking {
        val row = add(1)
        server.enqueue(response(503).setHeader("Retry-After", "0"))
        server.enqueue(receipt(row, 200, null))
        assertEquals(clockStart + 30_000, sync.drain())
        assertEquals(PENDING, dao[row].syncStatus)
        assertEquals(1, server.requestCount)
        now = dao[row].nextSyncAttemptAt
        assertNull(sync.drain())
        assertEquals(SYNCED, dao[row].syncStatus)
    }

    @Test
    fun largeRetryAfterOn503ReachesSynchronizerWithoutHiddenPostRetry() = runBlocking {
        val row = add(1)
        server.enqueue(response(503).setHeader("Retry-After", "2147483648"))

        val expected = now + 2_147_483_648_000L
        assertEquals(expected, sync.drain())
        assertEquals(PENDING, dao[row].syncStatus)
        assertEquals(MeasurementSyncFailure.TEMPORARY_SERVER_ERROR, dao[row].syncFailure)
        assertEquals(1, dao[row].syncAttempts)
        assertEquals(1, server.requestCount)

        now = expected - 1
        assertEquals(expected, newSynchronizer().drain())
        assertEquals(1, server.requestCount)
        server.enqueue(receipt(row, 200, null))
        now = expected
        assertNull(newSynchronizer().drain())
        assertEquals(2, server.requestCount)
        assertEquals(readRequest(), readRequest())
        assertEquals(SYNCED, dao[row].syncStatus)
    }

    @Test
    fun excessiveRetryAfterSaturatesBothConversionAndDeadline() = runBlocking {
        val overLong = add(1)
        val multiplicationOverflow = add(2)
        val additionOverflow = add(3)
        server.enqueue(response(503).setHeader("Retry-After", "99999999999999999999999999"))
        server.enqueue(response(503).setHeader("Retry-After", Long.MAX_VALUE.toString()))
        server.enqueue(response(429).setHeader("Retry-After", (Long.MAX_VALUE / 1_000).toString()))

        assertEquals(Long.MAX_VALUE, sync.drain())
        for (row in listOf(overLong, multiplicationOverflow, additionOverflow)) {
            assertEquals(PENDING, dao[row].syncStatus)
            assertEquals(Long.MAX_VALUE, dao[row].nextSyncAttemptAt)
            assertEquals(1, dao[row].syncAttempts)
        }
        assertEquals(3, server.requestCount)
    }

    @Test
    fun invalidNegativeMissingAndPastRetryAfterUseOrdinaryBackoff() = runBlocking {
        val values = listOf("-60", "invalid", null, "Fri, 02 Jan 2026 03:00:00 GMT")
        val rows = values.mapIndexed { index, value ->
            server.enqueue(response(503).apply {
                if (value != null) setHeader("Retry-After", value)
            })
            add(index + 1)
        }
        assertEquals(now + 30_000, sync.drain())
        rows.forEach { row ->
            assertEquals(now + 30_000, dao[row].nextSyncAttemptAt)
            assertEquals(PENDING, dao[row].syncStatus)
            assertEquals(1, dao[row].syncAttempts)
        }
        assertEquals(rows.size, server.requestCount)
    }

    @Test
    fun aLostResponseRetriesTheIdenticalRequest() = runBlocking {
        val row = add(1)
        server.enqueue(receipt(row, 201, null).setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST))
        assertEquals(clockStart + 30_000, sync.drain())
        assertEquals(MeasurementSyncFailure.NETWORK_ERROR, dao[row].syncFailure)
        val first = readRequest()
        now = dao[row].nextSyncAttemptAt

        server.enqueue(receipt(row, 200, null))
        assertNull(newSynchronizer().drain())
        assertEquals(first, readRequest())
        assertEquals(SYNCED, dao[row].syncStatus)
        assertEquals(2, dao[row].syncAttempts)
        assertNull(sync.drain())
        assertEquals(2, server.requestCount)
    }

    @Test
    fun publicGetAndMLabLocateHaveNoInstallationHeader() = runBlocking {
        val publicApi = Retrofit.Builder().baseUrl(server.url("/"))
            .addConverterFactory(GsonConverterFactory.create()).build().create(ApiService::class.java)
        server.enqueue(response(200, "[]"))
        publicApi.getAuditoriumMapRegions()
        val get = requireNotNull(server.takeRequest(3, TimeUnit.SECONDS))
        assertEquals("GET", get.method)
        assertNull(get.getHeader("X-Installation-Id"))

        server.enqueue(response(200, """{"results":[]}"""))
        val locate = Ndt7LocateClient(Ndt7HttpClientFactory.create(), server.url("/locate"))
        assertTrue(runCatching { locate.locateServers() }.exceptionOrNull() is IOException)
        val request = requireNotNull(server.takeRequest(3, TimeUnit.SECONDS))
        assertEquals("/locate", request.path)
        assertNull(request.getHeader("X-Installation-Id"))
    }

    @Test
    fun unavailableInstallationStorageDoesNotSendOrSpendAnAttempt() = runBlocking {
        val row = add(1)
        val senderWithoutId = MeasurementSender(api) { throw IOException("Storage unavailable") }
        val unavailable = MeasurementSynchronizer(dao, senderWithoutId, quota) { now }

        assertTrue(runCatching { unavailable.drain() }.exceptionOrNull() is IOException)
        assertEquals(row, dao[row])
        assertEquals(0, server.requestCount)
    }

    @Test
    fun repeatedQuotaResponsesKeepTheFifthAttemptAvailableAndStopEachBatch() = runBlocking {
        val wifi = add(1).copy(syncAttempts = 4).also { dao.rows[it.id] = it }
        val mobile = add(2, mobile = true)
        repeat(7) { index ->
            server.enqueue(quotaResponse("60"))
            val deadline = now + 60_000
            assertEquals(deadline, sync.drain())
            assertEquals(wifi, dao[wifi])
            assertEquals(mobile, dao[mobile])
            assertEquals(wifi.id, readRequest().second["clientMeasurementId"].asString)
            now = deadline - 1
            assertEquals(deadline, sync.drain())
            assertEquals(index + 1, server.requestCount)
            now++
        }
        server.enqueue(receipt(wifi, 200, null))
        server.enqueue(receipt(mobile, 201, mobile.auditoriumId))
        assertNull(sync.drain())
        assertEquals(SYNCED, dao[wifi].syncStatus)
        assertEquals(5, dao[wifi].syncAttempts)
        assertEquals(SYNCED, dao[mobile].syncStatus)
    }

    @Test
    fun restartKeepsAllTransportsPausedIncludingNewAndManuallyRequeuedRows() = runBlocking {
        val wifi = add(1)
        val mobile = add(2, mobile = true)
        server.enqueue(quotaResponse("86400"))
        val deadline = now + 86_400_000
        assertEquals(deadline, sync.drain())

        val restored = newSynchronizer(MeasurementServerQuota(quotaFile::read, quotaFile::write))
        val newMobile = add(3, mobile = true)
        val failed = add(4).copy(syncStatus = FAILED, syncAttempts = 5, syncFailure = MeasurementSyncFailure.NETWORK_ERROR)
        dao.rows[failed.id] = failed
        assertTrue(restored.requeue(failed.id, MeasurementSyncFailure.NETWORK_ERROR))
        val mode = AppModeStore()
        mode.select(AppMode.DEMO)
        val demo = add(5).copy(syncStatus = LOCAL_ONLY)
        dao.rows[demo.id] = demo
        var mlabStarted = false
        MLabMeasurementQuota().measure { mlabStarted = true }
        assertTrue(mlabStarted)
        mode.select(AppMode.MAIN)

        now = deadline - 1
        assertEquals(deadline, restored.drain())
        assertEquals(1, server.requestCount)
        val pending = listOf(wifi, mobile, newMobile, failed)
        now = deadline
        pending.forEach { row ->
            server.enqueue(receipt(row, 201, if (row.networkType == "MOBILE") row.auditoriumId else null))
        }
        assertNull(restored.drain())
        assertEquals(5, server.requestCount)
        pending.forEach { assertEquals(SYNCED, dao[it].syncStatus) }
        assertEquals(demo, dao[demo])
    }

    @Test
    fun restartRefundsPersistedQuotaReceiptBeforeRetrying() = runBlocking {
        val row = add(1).copy(syncAttempts = 4).also { dao.rows[it.id] = it }
        assertEquals(1, dao.claim(row.id, 4, now, now + 480_000))
        quota.record("60", now, MeasurementServerQuota.Refund(row.id, 5, row.nextSyncAttemptAt))
        val restored = newSynchronizer(MeasurementServerQuota(quotaFile::read, quotaFile::write))
        assertEquals(now + 60_000, restored.drain())
        assertEquals(row, dao[row])
        assertEquals(0, server.requestCount)
    }

    @Test
    fun parallelDrainsObserveTheSameQuotaBeforeTheNextDispatch() = runBlocking {
        val wifi = add(1)
        val mobile = add(2, mobile = true)
        val started = CompletableDeferred<Unit>()
        val respond = CompletableDeferred<Unit>()
        val parallelSync = synchronizerWithWifi {
            started.complete(Unit)
            respond.await()
            Response.error(429, """{"code":"MEASUREMENT_QUOTA_EXCEEDED"}""".toResponseBody())
        }
        val first = async { parallelSync.drain() }
        withTimeout(5_000) { started.await() }
        val second = async { parallelSync.drain() }
        respond.complete(Unit)
        val deadline = now + 300_000
        assertEquals(deadline, first.await())
        assertEquals(deadline, second.await())
        assertEquals(wifi, dao[wifi])
        assertEquals(mobile, dao[mobile])
    }

    @Test
    fun shorterQuotaResponseDoesNotReplacePersistedLongerDeadline() {
        val row = add(1)
        val refund = MeasurementServerQuota.Refund(row.id, 1, 0)
        quota.record("3600", now, refund)
        quota.finishRefund()
        val restored = MeasurementServerQuota(quotaFile::read, quotaFile::write)
        restored.record("1", now + 1_000, refund)
        assertEquals(now + 3_600_000, restored.resumeAt(now))
    }

    @Test
    fun invalidQuotaRetryAfterUsesFallbackAndHugeValueIsBounded() = runBlocking {
        val row = add(1)
        for ((header, millis) in listOf(
            null to 300_000L, "bogus" to 300_000L, "-4" to 300_000L, "0" to 300_000L,
            "999999999999999999999999999999" to 86_400_000L
        )) {
            server.enqueue(quotaResponse(header))
            val deadline = now + millis
            assertEquals(deadline, sync.drain())
            assertEquals(row, dao[row])
            now = deadline
        }
    }

    @Test
    fun rejectsInvalidInstallationAndHistoricalConflictWithoutChangingIds() = runBlocking {
        val invalid = add(1)
        val conflict = add(2, mobile = true)
        server.enqueue(response(400, """{"code":"INVALID_INSTALLATION_ID"}"""))
        server.enqueue(response(409, """{"code":"MEASUREMENT_ID_CONFLICT"}"""))

        assertNull(sync.drain())
        assertEquals(FAILED, dao[invalid].syncStatus)
        assertEquals(FAILED, dao[conflict].syncStatus)
        assertEquals(MeasurementSyncFailure.INVALID_INSTALLATION_ID, dao[invalid].syncFailure)
        assertEquals(MeasurementSyncFailure.ID_CONFLICT, dao[conflict].syncFailure)
        assertEquals(setOf(invalid.id, conflict.id), dao.rows.keys)
        assertFalse(sync.requeue(conflict.id, MeasurementSyncFailure.ID_CONFLICT))
        assertEquals(2, server.requestCount)
    }

    @Test
    fun keepsSameIdAfterSuccessfulPostAndLocalWriteFailure() = runBlocking {
        val row = add(1)
        val unaffected = add(2)
        dao.failNextFinishFor = row.id
        server.enqueue(receipt(row, 201, null))
        server.enqueue(receipt(unaffected, 201, null))
        try {
            sync.drain()
            fail("Ожидалась ошибка записи в Room")
        } catch (_: IllegalStateException) {
            assertEquals(PENDING, dao[row].syncStatus)
            assertEquals(SYNCED, dao[unaffected].syncStatus)
        }
        val first = readRequest()
        readRequest()
        now = dao[row].nextSyncAttemptAt
        server.enqueue(receipt(row, 200, null))

        assertNull(newSynchronizer().drain())
        assertEquals(first, readRequest())
        assertEquals(SYNCED, dao[row].syncStatus)
    }

    @Test
    fun limitsAutomaticRetriesAndAllowsOneManualRequeueForTransientFailure() = runBlocking {
        val row = add(1)
        repeat(5) { attempt ->
            server.enqueue(response(503).setHeader("Retry-After", "600"))
            sync.drain()
            assertEquals(attempt + 1, dao[row].syncAttempts)
            assertEquals(now + 600_000, dao[row].nextSyncAttemptAt)
            now = dao[row].nextSyncAttemptAt
        }
        assertEquals(FAILED, dao[row].syncStatus)
        assertNull(sync.drain())
        assertEquals(5, server.requestCount)
        assertTrue(sync.requeue(row.id, MeasurementSyncFailure.TEMPORARY_SERVER_ERROR))
        assertFalse(sync.requeue(row.id, MeasurementSyncFailure.TEMPORARY_SERVER_ERROR))
        server.enqueue(receipt(row, 200, null))
        assertNull(sync.drain())
        assertEquals(SYNCED, dao[row].syncStatus)
    }

    @Test
    fun queueIsBoundedAndOnlyIncludesVerifiedPendingMeasurements() = runBlocking {
        val unverified = add(99).copy(capturedByApp = false)
        val missingLocation = add(98).copy(campusLocationStatus = null)
        val local = add(97).copy(syncStatus = LOCAL_ONLY)
        val unknownLocation = add(96).copy(campusLocationStatus = CampusLocationStatus.UNKNOWN)
        val outside = add(95).copy(campusLocationStatus = CampusLocationStatus.OUTSIDE)
        val excluded = listOf(unverified, missingLocation, local, unknownLocation, outside)
        excluded.forEach { dao.rows[it.id] = it }
        val real = (1..9).map { add(it) }
        real.forEach { server.enqueue(receipt(it, 200, null)) }

        assertEquals(0L, sync.drain())
        assertEquals(8, server.requestCount)
        assertNull(newSynchronizer().drain())
        assertEquals(9, server.requestCount)
        excluded.forEach { assertEquals(it, dao[it]) }
    }

    @Test
    fun cancellationAfterReservationBeforeDispatchReleasesAttempt() = runBlocking {
        val row = add(1)
        val worker = CompletableDeferred<Job>()
        dao.afterClaim = { worker.await().cancel() }

        val job = launch { sync.drain() }
        worker.complete(job)
        job.join()

        assertTrue(job.isCancelled)
        assertEquals(0, server.requestCount)
        assertEquals(row, dao[row])
    }

    @Test
    fun cancellationDuringDispatchRetainsAttemptAndRecoveryUsesTheOriginalPayload() = runBlocking {
        val row = add(1)
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))
        val job = launch { sync.drain() }
        val original = withContext(Dispatchers.IO) { readRequest() }
        job.cancelAndJoin()

        assertTrue(job.isCancelled)
        assertEquals(row.copy(syncAttempts = 1, nextSyncAttemptAt = now + 30_000), dao[row])
        assertEquals(now + 30_000, newSynchronizer().drain())
        assertEquals(1, server.requestCount)

        now = dao[row].nextSyncAttemptAt
        server.enqueue(receipt(row, 200, null))
        assertNull(newSynchronizer().drain())

        assertEquals(original, readRequest())
        assertEquals(2, dao[row].syncAttempts)
        assertEquals(SYNCED, dao[row].syncStatus)
    }

    @Test
    fun cancellationAfterResponseStoresKnownSuccessEvenOnLastAttempt() = runBlocking {
        val row = add(1).copy(syncAttempts = 4).also { dao.rows[it.id] = it }
        val sync = synchronizerWithWifi { request ->
            val response = wifiReceipt(request)
            currentCoroutineContext().cancel()
            response
        }

        val job = launch { sync.drain() }
        job.join()

        assertTrue(job.isCancelled)
        assertEquals(5, dao[row].syncAttempts)
        assertEquals(SYNCED, dao[row].syncStatus)
        assertEquals(MeasurementMappingStatus.UNMAPPED, dao[row].serverMappingStatus)
        assertNull(dao[row].syncFailure)
    }

    @Test
    fun repeatedCancellationStopsAtLimitAndManualRetryReusesPayload() = runBlocking {
        val row = add(1)
        val requests = mutableListOf<WifiMeasurementRequestDto>()
        repeat(5) { previousAttempts ->
            val entered = CompletableDeferred<Unit>()
            val blocked = synchronizerWithWifi { request ->
                requests.add(request)
                entered.complete(Unit)
                awaitCancellation()
            }
            val job = launch { blocked.drain() }
            withTimeout(5_000) { entered.await() }
            job.cancelAndJoin()

            assertTrue(job.isCancelled)
            assertEquals(previousAttempts + 1, dao[row].syncAttempts)
            if (previousAttempts < 4) {
                val deadline = now + (30_000L shl previousAttempts)
                assertEquals(PENDING, dao[row].syncStatus)
                assertNull(dao[row].syncFailure)
                assertEquals(deadline, dao[row].nextSyncAttemptAt)
                now = deadline
            }
        }

        assertEquals(FAILED, dao[row].syncStatus)
        assertEquals(MeasurementSyncFailure.UNCONFIRMED, dao[row].syncFailure)
        val recovered = synchronizerWithWifi { request ->
            requests.add(request)
            wifiReceipt(request)
        }
        assertNull(recovered.drain())
        assertEquals(5, requests.size)

        assertTrue(recovered.requeue(row.id, MeasurementSyncFailure.UNCONFIRMED))
        assertNull(recovered.drain())
        assertEquals(6, requests.size)
        assertEquals(1, requests.distinct().size)
        assertEquals(row.id, requests.first().clientMeasurementId)
        assertEquals(1, dao[row].syncAttempts)
        assertEquals(SYNCED, dao[row].syncStatus)
    }

    @Test
    fun processLossAfterReservationRecoversWithoutRefundingTheAttempt() = runBlocking {
        val recoverable = add(1)
        val exhausted = add(2).copy(syncAttempts = 4).also { dao.rows[it.id] = it }
        val partialDeadline = now + 30_000
        val lastDeadline = now + 480_000

        // Моделируем гибель процесса после успешной записи резерва, до POST и без finally.
        assertEquals(1, dao.claim(recoverable.id, 0, now, partialDeadline))
        assertEquals(1, dao.claim(exhausted.id, 4, now, lastDeadline))
        assertEquals(partialDeadline, newSynchronizer().drain())
        assertEquals(0, server.requestCount)

        now = partialDeadline
        server.enqueue(receipt(recoverable, 201, null))
        assertEquals(lastDeadline, newSynchronizer().drain())
        assertEquals(recoverable.id, readRequest().second.get("clientMeasurementId").asString)
        assertEquals(2, dao[recoverable].syncAttempts)
        assertEquals(SYNCED, dao[recoverable].syncStatus)

        now = lastDeadline
        assertNull(newSynchronizer().drain())
        assertEquals(1, server.requestCount)
        assertEquals(5, dao[exhausted].syncAttempts)
        assertEquals(FAILED, dao[exhausted].syncStatus)
        assertEquals(MeasurementSyncFailure.UNCONFIRMED, dao[exhausted].syncFailure)
    }

    private fun synchronizerWithWifi(
        post: suspend (WifiMeasurementRequestDto) -> Response<MeasurementReceiptDto>
    ): MeasurementSynchronizer {
        val api = object : MeasurementApi {
            override suspend fun postWifi(installationId: String, request: WifiMeasurementRequestDto) = post(request)

            override suspend fun postMobile(installationId: String, request: MobileMeasurementRequestDto): Response<MeasurementReceiptDto> =
                error("Не ожидалось мобильное измерение")
        }
        return MeasurementSynchronizer(dao, MeasurementSender(api) { INSTALLATION_ID }, quota) { now }
    }

    private fun wifiReceipt(request: WifiMeasurementRequestDto): Response<MeasurementReceiptDto> =
        Response.success(
            MeasurementReceiptDto(UUID.fromString(request.clientMeasurementId), 12, Instant.parse(request.measuredAt),
                Instant.ofEpochMilli(now), null, MeasurementMappingStatus.UNMAPPED)
        )

    private fun newSynchronizer(quota: MeasurementServerQuota = this.quota) =
        MeasurementSynchronizer(dao, sender, quota) { now }

    private fun add(number: Int, mobile: Boolean = false): MeasurementEntity = MeasurementEntity(
        id = UUID(0, number.toLong()).toString(),
        networkType = if (mobile) "MOBILE" else "WIFI",
        downloadSpeed = 54.12345678901234,
        uploadSpeed = 7.123456789012345,
        latencyMs = if (mobile) 12.987654321 else null,
        bssid = if (mobile) null else "aa:bb:cc:dd:ee:ff",
        rssi = if (mobile) null else -68,
        operator = if (mobile) "MTS" else null,
        auditoriumId = 7,
        createdAt = clockStart + number,
        syncStatus = PENDING,
        capturedByApp = true,
        campusLocationStatus = CampusLocationStatus.INSIDE
    ).also { dao.rows[it.id] = it }

    private fun response(code: Int, body: String = """{"code":"SERVER_ERROR"}""") =
        MockResponse().setResponseCode(code).setHeader("Content-Type", "application/json").setBody(body)

    private fun quotaResponse(header: String?) = response(429, """{"code":"MEASUREMENT_QUOTA_EXCEEDED"}""")
        .apply { if (header != null) setHeader("Retry-After", header) }

    private fun receipt(row: MeasurementEntity, code: Int, auditoriumId: Long?) =
        response(code, receiptJson(row, auditoriumId))

    private fun receiptJson(row: MeasurementEntity, auditoriumId: Long?) = """
        {"clientMeasurementId":"${row.id}","id":12,"measuredAt":"${Instant.ofEpochMilli(row.createdAt)}",
         "receivedAt":"2026-01-02T04:05:06.123456Z","auditoriumId":$auditoriumId,
         "mappingStatus":"${if (auditoriumId == null) "UNMAPPED" else "MAPPED"}"}
    """.trimIndent()

    private fun readRequest(): Pair<String?, JsonObject> {
        val request = requireNotNull(server.takeRequest(3, TimeUnit.SECONDS))
        assertEquals(listOf(INSTALLATION_ID), request.headers.values("X-Installation-Id"))
        return request.path to JsonParser.parseString(request.body.readUtf8()).asJsonObject
    }

    private companion object {
        const val INSTALLATION_ID = "b3ce3150-e351-4938-8edc-a56a47195671"
    }

    private class Queue : MeasurementSyncDao {
        val rows = linkedMapOf<String, MeasurementEntity>()
        var failNextFinishFor: String? = null
        var afterClaim: suspend () -> Unit = {}

        operator fun get(row: MeasurementEntity): MeasurementEntity = rows.getValue(row.id)

        private fun pending() = rows.values.filter {
            it.syncStatus == PENDING && it.capturedByApp && it.campusLocationStatus == CampusLocationStatus.INSIDE
        }

        override suspend fun getDue(now: Long, limit: Int) = pending()
            .filter { it.nextSyncAttemptAt <= now }
            .sortedWith(compareBy({ it.nextSyncAttemptAt }, { it.createdAt }, { it.id }))
            .take(limit)

        override suspend fun getNextAttemptAt() = pending().minOfOrNull { it.nextSyncAttemptAt }

        override suspend fun claim(id: String, previousAttempts: Int, now: Long, recoverAt: Long): Int {
            val claimed = changePending(id, previousAttempts) {
                if (it.nextSyncAttemptAt > now) null
                else it.copy(syncAttempts = previousAttempts + 1, nextSyncAttemptAt = recoverAt)
            }
            if (claimed == 1) afterClaim()
            return claimed
        }

        override suspend fun release(id: String, claimedAttempt: Int, previousAttempts: Int, previousDue: Long): Int =
            changePending(id, claimedAttempt) { it.copy(syncAttempts = previousAttempts, nextSyncAttemptAt = previousDue) }

        override suspend fun finish(
            id: String,
            attempt: Int,
            status: MeasurementSyncStatus,
            mappingStatus: MeasurementMappingStatus?,
            failure: MeasurementSyncFailure?,
            nextAttemptAt: Long
        ): Int {
            if (id == failNextFinishFor) {
                failNextFinishFor = null
                error("Имитируем сбой Room")
            }
            return changePending(id, attempt) {
                it.copy(syncStatus = status, serverMappingStatus = mappingStatus,
                    syncFailure = failure, nextSyncAttemptAt = nextAttemptAt)
            }
        }

        override suspend fun requeue(id: String, failure: MeasurementSyncFailure): Int {
            val row = rows[id] ?: return 0
            if (row.syncStatus != FAILED || row.syncFailure != failure || !row.capturedByApp ||
                row.campusLocationStatus != CampusLocationStatus.INSIDE
            ) return 0
            rows[id] = row.copy(syncStatus = PENDING, syncAttempts = 0, syncFailure = null)
            return 1
        }

        private fun changePending(id: String, attempts: Int, change: (MeasurementEntity) -> MeasurementEntity?): Int {
            val row = pending().find { it.id == id && it.syncAttempts == attempts } ?: return 0
            rows[id] = change(row) ?: return 0
            return 1
        }
    }
}
