package com.livesignalmap.mobile

import android.app.Application
import androidx.room.Room
import androidx.work.WorkManager
import com.livesignalmap.mobile.data.AppModeStore
import com.livesignalmap.mobile.data.MLabConsentStore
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
import com.livesignalmap.mobile.data.sync.MeasurementSender
import com.livesignalmap.mobile.data.sync.MeasurementSynchronizer
import com.livesignalmap.mobile.data.sync.MeasurementSyncWork
import com.livesignalmap.mobile.domain.service.MeasurementMetadataSource
import com.livesignalmap.mobile.domain.service.NetworkMonitor

class LiveSignalMapApplication : Application() {
    private val appSettings by lazy { getSharedPreferences("app_settings", MODE_PRIVATE) }

    val appMode by lazy {
        AppModeStore(
            read = { appSettings.getString("app_mode", null) },
            persist = { appSettings.edit().putString("app_mode", it).apply() }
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
    internal val measurementSyncWork by lazy {
        MeasurementSyncWork(WorkManager.getInstance(this))
    }
    internal val measurementSynchronizer by lazy {
        MeasurementSynchronizer(database.measurementSyncDao(), MeasurementSender(RetrofitClient.measurementApi))
    }

    override fun onCreate() {
        super.onCreate()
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
            uploadClient = Ndt7UploadClient(ndt7HttpClient)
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
