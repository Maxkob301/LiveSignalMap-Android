package com.livesignalmap.mobile

import android.app.Application
import android.os.SystemClock
import android.provider.Settings
import androidx.room.Room
import androidx.work.WorkManager
import com.livesignalmap.mobile.data.AppModeStore
import com.livesignalmap.mobile.data.AppMode
import com.livesignalmap.mobile.data.LaunchPreferences
import com.livesignalmap.mobile.data.MLabConsentStore
import com.livesignalmap.mobile.data.MLabMeasurementQuota
import com.livesignalmap.mobile.data.local.AppDatabase
import com.livesignalmap.mobile.data.local.MIGRATION_1_2
import com.livesignalmap.mobile.data.local.MIGRATION_2_3
import com.livesignalmap.mobile.data.local.MIGRATION_3_4
import com.livesignalmap.mobile.data.location.AndroidCampusLocationChecker
import com.livesignalmap.mobile.domain.service.CampusLocationChecker
import com.livesignalmap.mobile.data.repository.DemoHeatmapSource
import com.livesignalmap.mobile.data.repository.MeasurementRepository
import com.livesignalmap.mobile.domain.service.SpeedTestService
import com.livesignalmap.mobile.data.speedtest.ndt7.Ndt7HttpClientFactory
import com.livesignalmap.mobile.data.speedtest.ndt7.Ndt7LocateClient
import com.livesignalmap.mobile.data.speedtest.ndt7.Ndt7SpeedTestService
import com.livesignalmap.mobile.data.speedtest.ndt7.download.Ndt7DownloadClient
import com.livesignalmap.mobile.data.speedtest.ndt7.upload.Ndt7UploadClient
import com.livesignalmap.mobile.data.network.AndroidMeasurementMetadataSource
import com.livesignalmap.mobile.data.network.AndroidNetworkMonitor
import com.livesignalmap.mobile.data.network.RetrofitClient
import com.livesignalmap.mobile.data.sync.InstallationIdStore
import com.livesignalmap.mobile.data.sync.MeasurementSender
import com.livesignalmap.mobile.data.sync.MeasurementServerQuota
import com.livesignalmap.mobile.data.sync.MeasurementSynchronizer
import com.livesignalmap.mobile.data.sync.MeasurementSyncWork
import com.livesignalmap.mobile.data.sync.SyncStateFile
import com.livesignalmap.mobile.domain.service.MeasurementMetadataSource
import com.livesignalmap.mobile.domain.service.NetworkMonitor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File

class LiveSignalMapApplication : Application() {
    private val appSettings by lazy { getSharedPreferences("app_settings", MODE_PRIVATE) }
    internal val launchPreferences by lazy {
        LaunchPreferences(appSettings) { getDatabasePath("livesignalmap.db").exists() }
    }
    private val onboardingPending by lazy { MutableStateFlow(launchPreferences.needsOnboarding) }
    internal val showOnboarding by lazy { onboardingPending.asStateFlow() }

    val appMode by lazy {
        AppModeStore(
            read = { appSettings.getString("app_mode", null) },
            persist = {
                if (appSettings.getString("app_mode", null) != it) {
                    appSettings.edit().putString("app_mode", it).apply()
                }
            }
        )
    }
    val mLabConsent by lazy {
        val key = "mlab_consent_notice_version"
        MLabConsentStore(
            readVersion = { appSettings.getInt(key, 0) },
            persistVersion = { version ->
                val editor = appSettings.edit()
                if (version == null) editor.remove(key) else editor.putInt(key, version)
                editor.apply()
            }
        )
    }
    val demoHeatmapSource by lazy {
        DemoHeatmapSource { assets.open("demo_auditoriums.tsv").bufferedReader().use { it.readText() } }
    }

    val mLabMeasurementQuota by lazy {
        val key = "mlab_measurement_quota"
        MLabMeasurementQuota(
            elapsedMillis = SystemClock::elapsedRealtime,
            bootCount = Settings.Global.getInt(contentResolver, Settings.Global.BOOT_COUNT, -1)
                .takeIf { it >= 0 },
            read = { appSettings.getString(key, null) },
            persist = { check(appSettings.edit().putString(key, it).commit()) },
            io = Dispatchers.IO
        )
    }

    val database: AppDatabase by lazy {
        Room.databaseBuilder(
            applicationContext,
            AppDatabase::class.java,
            "livesignalmap.db"
        )
            .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)
            .build()
    }
    val measurementRepository: MeasurementRepository by lazy {
        MeasurementRepository(database.measurementDao()) { measurementSyncWork.enqueue() }
    }
    private val installationId by lazy {
        val file = SyncStateFile(File(noBackupFilesDir, "installation-id"))
        InstallationIdStore(file::read, file::write)
    }
    private val measurementServerQuota by lazy {
        val file = SyncStateFile(File(noBackupFilesDir, "measurement-server-quota"))
        MeasurementServerQuota(file::read, file::write)
    }
    internal val measurementSyncWork by lazy {
        MeasurementSyncWork(WorkManager.getInstance(this), measurementServerQuota)
    }
    internal val measurementSynchronizer by lazy {
        MeasurementSynchronizer(
            database.measurementSyncDao(),
            MeasurementSender(RetrofitClient.measurementApi, installationId::get),
            measurementServerQuota
        )
    }

    override fun onCreate() {
        super.onCreate()
        if (canSyncMeasurements()) startMeasurementSync()
    }

    internal fun canSyncMeasurements(): Boolean =
        !onboardingPending.value && appMode.selection.value.mode == AppMode.MAIN

    internal suspend fun completeOnboarding(mode: AppMode): Boolean = withContext(NonCancellable) {
        if (!withContext(Dispatchers.IO) { launchPreferences.saveOnboarding(mode) }) return@withContext false
        appMode.select(mode)
        onboardingPending.value = false
        if (canSyncMeasurements()) startMeasurementSync()
        true
    }

    internal fun selectMode(mode: AppMode) {
        if (appMode.selection.value.mode == mode) return
        appMode.select(mode)
        if (canSyncMeasurements()) {
            startMeasurementSync()
        } else {
            val workManager = WorkManager.getInstance(this)
            for (name in listOf(MeasurementSyncWork.QUEUE, MeasurementSyncWork.WAKE,
                MeasurementSyncWork.QUOTA_WAKE, MeasurementSyncWork.RECOVERY)) {
                workManager.cancelUniqueWork(name)
            }
        }
    }

    private fun startMeasurementSync() {
        measurementSyncWork.installRecovery()
        measurementSyncWork.enqueue()
    }

    private val ndt7HttpClient by lazy {
        Ndt7HttpClientFactory.create()
    }

    val speedTestService: SpeedTestService by lazy {
        Ndt7SpeedTestService(
            locateClient = Ndt7LocateClient(ndt7HttpClient),
            downloadClient = Ndt7DownloadClient(ndt7HttpClient),
            uploadClient = Ndt7UploadClient(ndt7HttpClient),
            reserveAdditionalDownload = mLabMeasurementQuota::reserve
        )
    }
    val networkMonitor: NetworkMonitor by lazy {
        AndroidNetworkMonitor(applicationContext)
    }
    val measurementMetadataSource: MeasurementMetadataSource by lazy {
        AndroidMeasurementMetadataSource(applicationContext)
    }
    val campusLocationChecker: CampusLocationChecker by lazy {
        AndroidCampusLocationChecker(applicationContext)
    }
}
