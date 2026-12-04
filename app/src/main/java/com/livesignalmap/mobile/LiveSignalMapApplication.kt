package com.livesignalmap.mobile

import android.app.Application
import androidx.room.Room
import com.livesignalmap.mobile.data.local.AppDatabase
import com.livesignalmap.mobile.data.repository.MeasurementRepository
import com.livesignalmap.mobile.domain.service.SpeedTestService
import com.livesignalmap.mobile.data.speedtest.ndt7.Ndt7HttpClientFactory
import com.livesignalmap.mobile.data.speedtest.ndt7.Ndt7LocateClient
import com.livesignalmap.mobile.data.speedtest.ndt7.Ndt7SpeedTestService
import com.livesignalmap.mobile.data.speedtest.ndt7.download.Ndt7DownloadClient
import com.livesignalmap.mobile.data.speedtest.ndt7.upload.Ndt7UploadClient
import com.livesignalmap.mobile.data.network.AndroidMeasurementMetadataSource
import com.livesignalmap.mobile.data.network.AndroidNetworkMonitor
import com.livesignalmap.mobile.domain.service.MeasurementMetadataSource
import com.livesignalmap.mobile.domain.service.NetworkMonitor

class LiveSignalMapApplication : Application() {

    val database: AppDatabase by lazy {
        Room.databaseBuilder(
            applicationContext,
            AppDatabase::class.java,
            "livesignalmap.db"
        ).build()
    }
    val measurementRepository: MeasurementRepository by lazy {
        MeasurementRepository(database.measurementDao())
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
}
