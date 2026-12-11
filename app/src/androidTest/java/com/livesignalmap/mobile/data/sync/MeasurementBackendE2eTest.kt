package com.livesignalmap.mobile.data.sync

import com.livesignalmap.mobile.data.MLabConsentStore

import android.Manifest
import android.content.Context
import android.os.Process
import android.content.pm.PackageManager
import android.util.Log
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.gson.GsonBuilder
import com.livesignalmap.mobile.BuildConfig
import com.livesignalmap.mobile.LiveSignalMapApplication
import com.livesignalmap.mobile.MainActivity
import com.livesignalmap.mobile.data.local.entity.MeasurementEntity
import com.livesignalmap.mobile.data.network.RetrofitClient
import com.livesignalmap.mobile.domain.model.MeasurementMappingStatus
import com.livesignalmap.mobile.domain.model.MeasurementMetadata
import com.livesignalmap.mobile.domain.model.MeasurementSyncFailure
import com.livesignalmap.mobile.domain.model.MeasurementSyncStatus
import com.livesignalmap.mobile.domain.model.NetworkState
import com.livesignalmap.mobile.domain.model.NetworkTransport
import com.livesignalmap.mobile.domain.model.SpeedTestResult
import com.livesignalmap.mobile.domain.service.MeasurementMetadataSource
import com.livesignalmap.mobile.domain.service.NetworkMonitor
import com.livesignalmap.mobile.domain.service.SpeedTestService
import com.livesignalmap.mobile.ui.measurement.MeasurementViewModel
import com.livesignalmap.mobile.ui.measurement.SpeedTestState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class MeasurementBackendE2eTest {
    @Test
    fun wifiWithoutMappingIsDelivered() = runBlocking<Unit> {
        verifyWifiDelivery(MeasurementMappingStatus.UNMAPPED)
    }

    @Test
    fun wifiWithMappingIsDelivered() = runBlocking<Unit> {
        verifyWifiDelivery(MeasurementMappingStatus.MAPPED)
    }

    @Test
    fun wifiIsPendingAfterBackendOutage() = runBlocking<Unit> {
        withWifiMeasurement { app, saved -> verifyPendingAfterNetworkError(app, saved) }
    }

    @Test
    fun wifiIsPendingAfterResponseLoss() = runBlocking<Unit> {
        withWifiMeasurement(
            backend = RESPONSE_LOSS_BACKEND,
            speed = SpeedTestResult(downloadMbps = 71.625, uploadMbps = 21.375, latencyMs = 16.125)
        ) { app, saved -> verifyPendingAfterNetworkError(app, saved) }
    }

    @Test
    fun pendingWifiIsDeliveredAfterProcessRestart() = runBlocking<Unit> {
        verifyRecovery(DEFAULT_BACKEND)
    }

    @Test
    fun pendingWifiIsDeliveredAfterResponseLoss() = runBlocking<Unit> {
        verifyRecovery(RESPONSE_LOSS_BACKEND)
    }

    private suspend fun verifyPendingAfterNetworkError(app: LiveSignalMapApplication, saved: MeasurementEntity) {
        val attempted = withTimeout(35_000) {
            app.database.measurementDao().observeAll().first { rows ->
                rows.any { row ->
                    row.id == saved.id &&
                        (row.syncFailure != null || row.syncStatus != MeasurementSyncStatus.PENDING)
                }
            }.single { it.id == saved.id }
        }
        assertEquals(MeasurementSyncStatus.PENDING, attempted.syncStatus)
        assertEquals(MeasurementSyncFailure.NETWORK_ERROR, attempted.syncFailure)
        assertEquals("Останавливайте процесс после первой неудачной попытки", 1, attempted.syncAttempts)
        assertTrue("Ожидается время следующего повтора", attempted.nextSyncAttemptAt > System.currentTimeMillis())
        val snapshot = QueueSnapshot(Process.myPid(), attempted.syncAttempts, immutablePayload(attempted))
        assertTrue(
            app.getSharedPreferences(QUEUE_SNAPSHOTS, Context.MODE_PRIVATE).edit()
                .putString(attempted.id, gson.toJson(snapshot)).commit()
        )
        Log.i(
            "LiveSignalMapE2E",
            "UUID=${attempted.id}, syncStatus=PENDING, syncAttempts=${attempted.syncAttempts}, " +
                "nextSyncAttemptAt=${attempted.nextSyncAttemptAt}, queueRunId=${queueRunId()}"
        )
    }

    private suspend fun verifyRecovery(backend: String) {
        val app = isolatedApplication(backend)
        val argument = requireNotNull(InstrumentationRegistry.getArguments().getString("measurementId")) {
            "Передайте исходный UUID параметром measurementId"
        }
        val id = UUID.fromString(argument).toString()
        val encoded = requireNotNull(app.getSharedPreferences(QUEUE_SNAPSHOTS, Context.MODE_PRIVATE).getString(id, null)) {
            "Нет снимка PENDING для указанного UUID"
        }
        val snapshot = gson.fromJson(encoded, QueueSnapshot::class.java)
        assertNotEquals("Восстановление нужно проверить в новом процессе", snapshot.processId, Process.myPid())

        ActivityScenario.launch(MainActivity::class.java).use {
            val dao = app.database.measurementDao()
            val persisted = requireNotNull(dao.getById(id))
            assertEquals(snapshot.payload, immutablePayload(persisted))
            assertTrue(persisted.syncStatus in setOf(MeasurementSyncStatus.PENDING, MeasurementSyncStatus.SYNCED))

            val delivered = awaitDelivery(app, id, MeasurementMappingStatus.MAPPED)
            assertEquals(snapshot.payload, immutablePayload(delivered))
            assertEquals(snapshot.attempts + 1, delivered.syncAttempts)
            Log.i("LiveSignalMapE2E", "UUID=$id, queueRecovery=DELIVERED, queueRunId=${queueRunId()}")
        }
    }

    private suspend fun verifyWifiDelivery(mappingStatus: MeasurementMappingStatus) {
        withWifiMeasurement { app, saved -> awaitDelivery(app, saved.id, mappingStatus) }
    }

    private suspend fun withWifiMeasurement(
        backend: String = DEFAULT_BACKEND,
        speed: SpeedTestResult = STANDARD_SPEED,
        block: suspend (LiveSignalMapApplication, MeasurementEntity) -> Unit
    ) {
        val app = isolatedApplication(backend)
        if (backend == RESPONSE_LOSS_BACKEND) {
            assertTrue("Перед проверкой потери ответа очередь должна быть пуста",
                app.database.measurementDao().getPending().isEmpty())
        }
        ActivityScenario.launch(MainActivity::class.java).use {
            val network = app.networkMonitor.getCurrentState()
            assertEquals("Для проверки требуется Wi-Fi", NetworkTransport.WIFI, network.transport)
            val bssid = withTimeout(15_000) {
                app.measurementMetadataSource.withSession(network) { session -> session.verify().bssid }
            }
            assertEquals("Убедитесь, что эмулятор использует ожидаемый BSSID", WIFI_BSSID, bssid)
            // Для Wi-Fi сервер определяет аудиторию только по BSSID.
            val saved = saveMeasurement(app, app.networkMonitor, app.measurementMetadataSource, null, speed)
            assertEquals(WIFI_BSSID, saved.bssid)
            block(app, saved)
        }
    }

    @Test
    fun mobileWithTestMetadataIsDelivered() = runBlocking<Unit> {
        val app = isolatedApplication()
        ActivityScenario.launch(MainActivity::class.java).use {
            val auditorium = withTimeout(20_000) {
                RetrofitClient.apiService.getAuditoriumMapRegions().single {
                    it.roomCode == "STR20-F1-128" && it.regionId == "room_013"
                }
            }
            assertEquals(3L, auditorium.auditoriumId)
            // Эмулятор остаётся онлайн по Wi-Fi, а замер получает стабильные тестовые данные Mobile.
            val state = NetworkState(128L, NetworkTransport.CELLULAR, true, true, false)
            val monitor = object : NetworkMonitor {
                override val networkState = MutableStateFlow(state)
                override fun getCurrentState() = state
            }
            val metadata = object : MeasurementMetadataSource {
                override suspend fun <T> withSession(
                    network: NetworkState,
                    operation: suspend (MeasurementMetadataSource.Session) -> T
                ): T = operation(MeasurementMetadataSource.Session { MeasurementMetadata(operator = "E2E Mobile") })
            }
            val saved = saveMeasurement(app, monitor, metadata, auditorium.auditoriumId)
            assertEquals("MOBILE", saved.networkType)
            assertEquals(auditorium.auditoriumId, saved.auditoriumId)
            assertEquals("E2E Mobile", saved.operator)
            val delivered = awaitDelivery(app, saved.id, MeasurementMappingStatus.MAPPED)
            Log.i(
                "LiveSignalMapE2E",
                "UUID=${delivered.id}, mobileDelivery=SYNCED, measuredAtEpochMs=${delivered.createdAt}, queueRunId=${queueRunId()}"
            )
        }
    }

    private fun isolatedApplication(backend: String = DEFAULT_BACKEND): LiveSignalMapApplication {
        assumeTrue(
            "Сквозной тест требует явного запуска для отдельного Debug APK и локального стенда",
            InstrumentationRegistry.getArguments().getString("livesignalmapE2e") == "true" &&
                BuildConfig.APPLICATION_ID.endsWith(".e2e") &&
                BuildConfig.LIVE_SIGNAL_MAP_BASE_URL == backend
        )
        return ApplicationProvider.getApplicationContext<LiveSignalMapApplication>().also { app ->
            assertTrue(
                "Предоставьте приложению точное местоположение перед запуском",
                app.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
            )
        }
    }

    private suspend fun saveMeasurement(
        app: LiveSignalMapApplication,
        networkMonitor: NetworkMonitor,
        metadataSource: MeasurementMetadataSource,
        auditoriumId: Long?,
        speed: SpeedTestResult = STANDARD_SPEED
    ): MeasurementEntity {
        val dao = app.database.measurementDao()
        val previousIds = dao.observeAll().first().mapTo(mutableSetOf()) { it.id }
        val model = MeasurementViewModel(
            repository = app.measurementRepository,
            speedTestService = object : SpeedTestService {
                override suspend fun measure() = speed
            },
            networkMonitor = networkMonitor,
            metadataSource = metadataSource,
            campusLocationChecker = app.campusLocationChecker,
            mLabConsent = MLabConsentStore(readVersion = { MLabConsentStore.CURRENT_NOTICE_VERSION })
        )
        try {
            withContext(Dispatchers.Main) { model.startMeasurement(auditoriumId) }
            val terminal = withTimeout(30_000) {
                model.speedTestState.first {
                    it is SpeedTestState.Success || it is SpeedTestState.Error || it is SpeedTestState.ConfirmLocal
                }
            }
            val success = terminal as? SpeedTestState.Success
                ?: error("Измерение не сохранилось для отправки: $terminal")
            assertEquals(MeasurementSyncStatus.PENDING, success.savedStatus)
            val startedAt = success.result.startedAt.toEpochMilli()
            return dao.observeAll().first().single { it.id !in previousIds && it.createdAt == startedAt }
        } finally {
            withContext(Dispatchers.Main) { model.cancelMeasurement() }
        }
    }

    private suspend fun awaitDelivery(
        app: LiveSignalMapApplication,
        id: String,
        mappingStatus: MeasurementMappingStatus
    ): MeasurementEntity {
        val delivered = withTimeout(120_000) {
            app.database.measurementDao().observeAll().first { rows ->
                rows.any { it.id == id && it.syncStatus != MeasurementSyncStatus.PENDING }
            }.single { it.id == id }
        }
        assertEquals("Итог синхронизации: ${delivered.syncFailure}", MeasurementSyncStatus.SYNCED, delivered.syncStatus)
        assertEquals(mappingStatus, delivered.serverMappingStatus)
        Log.i("LiveSignalMapE2E", "UUID=$id, mappingStatus=${delivered.serverMappingStatus}")
        return delivered
    }

    // Снимок хранится отдельно от Room. Поля доставки меняются между этапами, данные замера должны совпасть.
    private fun immutablePayload(row: MeasurementEntity): String = gson.toJson(
        row.copy(
            syncStatus = MeasurementSyncStatus.PENDING,
            serverMappingStatus = null,
            syncAttempts = 0,
            syncFailure = null,
            nextSyncAttemptAt = 0
        )
    )

    private fun queueRunId(): String? = InstrumentationRegistry.getArguments().getString("queueRunId")

    private data class QueueSnapshot(val processId: Int, val attempts: Int, val payload: String)

    private companion object {
        const val WIFI_BSSID = "00:13:10:85:fe:01"
        const val DEFAULT_BACKEND = "http://10.0.2.2:18081/"
        const val RESPONSE_LOSS_BACKEND = "http://10.0.2.2:18082/"
        val STANDARD_SPEED = SpeedTestResult(downloadMbps = 64.125, uploadMbps = 13.375, latencyMs = null)
        const val QUEUE_SNAPSHOTS = "livesignalmap_e2e_queue_snapshots"
        val gson = GsonBuilder().serializeNulls().create()
    }
}
