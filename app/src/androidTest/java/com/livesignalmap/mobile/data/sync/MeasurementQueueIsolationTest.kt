package com.livesignalmap.mobile.data.sync

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.livesignalmap.mobile.data.local.AppDatabase
import com.livesignalmap.mobile.data.local.entity.MeasurementEntity
import com.livesignalmap.mobile.data.network.MeasurementApi
import com.livesignalmap.mobile.domain.model.CampusLocationStatus
import com.livesignalmap.mobile.domain.model.MeasurementMappingStatus
import com.livesignalmap.mobile.domain.model.MeasurementSyncFailure
import com.livesignalmap.mobile.domain.model.MeasurementSyncStatus
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import java.time.Instant
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList

@RunWith(AndroidJUnit4::class)
class MeasurementQueueIsolationTest {
    private lateinit var database: AppDatabase
    private lateinit var synchronizer: MeasurementSynchronizer
    private lateinit var sender: MeasurementSender
    private val postedIds = CopyOnWriteArrayList<String>()

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(), AppDatabase::class.java
        ).build()
        // Учитываем каждый запрос до отправки в сеть и возвращаем тестовое подтверждение.
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            check(request.method == "POST" && request.url.encodedPath == "/api/v2/measurements/wifi")
            val body = Buffer()
            requireNotNull(request.body).writeTo(body)
            val payload = JsonParser.parseString(body.readUtf8()).asJsonObject
            val id = payload.get("clientMeasurementId").asString
            postedIds.add(id)
            val receipt = JsonObject().apply {
                addProperty("clientMeasurementId", id)
                addProperty("id", 1)
                addProperty("measuredAt", payload.get("measuredAt").asString)
                addProperty("receivedAt", Instant.ofEpochMilli(NOW).toString())
                addProperty("auditoriumId", 3)
                addProperty("mappingStatus", "MAPPED")
            }
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
                .code(201).message("Created")
                .body(receipt.toString().toResponseBody("application/json".toMediaType())).build()
        }.build()
        val api = Retrofit.Builder().baseUrl("https://measurement-queue-test.invalid/")
            .client(client).addConverterFactory(GsonConverterFactory.create())
            .build().create(MeasurementApi::class.java)
        sender = MeasurementSender(api)
        synchronizer = MeasurementSynchronizer(database.measurementSyncDao(), sender) { NOW }
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun excludedMeasurementsNeverReachHttpOrConsumeAttempts() = runBlocking<Unit> {
        val excluded = listOf(
            measurement().copy(syncStatus = MeasurementSyncStatus.LOCAL_ONLY),
            measurement().copy(capturedByApp = false),
            measurement().copy(campusLocationStatus = null),
            measurement().copy(campusLocationStatus = CampusLocationStatus.UNKNOWN),
            measurement().copy(campusLocationStatus = CampusLocationStatus.OUTSIDE),
            measurement().copy(
                syncStatus = MeasurementSyncStatus.SYNCED,
                serverMappingStatus = MeasurementMappingStatus.MAPPED,
                syncAttempts = 2
            ),
            measurement().copy(
                syncStatus = MeasurementSyncStatus.FAILED,
                syncFailure = MeasurementSyncFailure.NETWORK_ERROR,
                syncAttempts = 5
            )
        )
        val dao = database.measurementDao()
        for (row in excluded) dao.insert(row)

        assertTrue(database.measurementSyncDao().getDue(NOW, 20).isEmpty())
        assertNull(database.measurementSyncDao().getNextAttemptAt())
        repeat(2) { assertNull(synchronizer.drain()) }

        assertTrue("Исключённые записи не должны инициировать POST", postedIds.isEmpty())
        for (row in excluded) assertEquals(row, dao.getById(row.id))
    }

    @Test
    fun drainSendsPendingAndRetriesFailedOnlyAfterExplicitRequeue() = runBlocking<Unit> {
        val pending = measurement()
        val retryable = measurement().copy(
            syncStatus = MeasurementSyncStatus.FAILED,
            syncFailure = MeasurementSyncFailure.NETWORK_ERROR,
            syncAttempts = 5
        )
        val permanent = measurement().copy(
            syncStatus = MeasurementSyncStatus.FAILED,
            syncFailure = MeasurementSyncFailure.ID_CONFLICT,
            syncAttempts = 1
        )
        val dao = database.measurementDao()
        for (row in listOf(pending, retryable, permanent)) dao.insert(row)

        assertNull(synchronizer.drain())
        assertEquals(listOf(pending.id), postedIds.toList())
        assertEquals(MeasurementSyncStatus.SYNCED, dao.getById(pending.id)?.syncStatus)
        assertEquals(1, dao.getById(pending.id)?.syncAttempts)
        assertEquals(retryable, dao.getById(retryable.id))
        assertEquals(permanent, dao.getById(permanent.id))

        assertFalse(synchronizer.requeue(permanent.id, MeasurementSyncFailure.ID_CONFLICT))
        assertTrue(synchronizer.requeue(retryable.id, MeasurementSyncFailure.NETWORK_ERROR))
        assertNull(synchronizer.drain())
        assertEquals(listOf(pending.id, retryable.id), postedIds.toList())
        val retried = requireNotNull(dao.getById(retryable.id))
        assertEquals(MeasurementSyncStatus.SYNCED, retried.syncStatus)
        assertEquals(MeasurementMappingStatus.MAPPED, retried.serverMappingStatus)
        assertEquals(1, retried.syncAttempts)
        assertEquals(permanent, dao.getById(permanent.id))
    }

    @Test
    fun reservedAttemptSurvivesReopeningRoomWithoutARefund() = runBlocking<Unit> {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "reserved-attempt-${UUID.randomUUID()}.db"
        val row = measurement()
        val deadline = NOW + 30_000
        try {
            val first = Room.databaseBuilder(context, AppDatabase::class.java, name).build()
            try {
                first.measurementDao().insert(row)
                assertEquals(1, first.measurementSyncDao().claim(row.id, 0, NOW, deadline))
                // Закрываем БД, оставив только сохранённый резерв, как после гибели процесса до POST.
            } finally {
                first.close()
            }

            val reopened = Room.databaseBuilder(context, AppDatabase::class.java, name).build()
            try {
                val dao = reopened.measurementDao()
                assertEquals(row.copy(syncAttempts = 1, nextSyncAttemptAt = deadline), dao.getById(row.id))
                assertEquals(deadline, MeasurementSynchronizer(reopened.measurementSyncDao(), sender) { NOW }.drain())
                assertTrue(postedIds.isEmpty())

                assertNull(MeasurementSynchronizer(reopened.measurementSyncDao(), sender) { deadline }.drain())
                assertEquals(listOf(row.id), postedIds.toList())
                assertEquals(2, dao.getById(row.id)?.syncAttempts)
                assertEquals(MeasurementSyncStatus.SYNCED, dao.getById(row.id)?.syncStatus)
            } finally {
                reopened.close()
            }
        } finally {
            context.deleteDatabase(name)
        }
    }

    private fun measurement() = MeasurementEntity(
        id = UUID.randomUUID().toString(),
        networkType = "WIFI",
        downloadSpeed = 64.125,
        uploadSpeed = 13.375,
        latencyMs = null,
        bssid = "00:13:10:85:fe:01",
        rssi = -50,
        operator = null,
        auditoriumId = null,
        createdAt = NOW - 1_000,
        syncStatus = MeasurementSyncStatus.PENDING,
        capturedByApp = true,
        campusLocationStatus = CampusLocationStatus.INSIDE
    )

    private companion object {
        const val NOW = 1_798_000_000_000L
    }
}
