package com.livesignalmap.mobile.data.local

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import com.livesignalmap.mobile.data.local.dao.MeasurementDao
import com.livesignalmap.mobile.data.local.entity.MeasurementEntity

@Database(
    entities = [MeasurementEntity::class],
    version = 3,
    exportSchema = true
)
@TypeConverters(MeasurementSyncStatusConverter::class)
abstract class AppDatabase : RoomDatabase() {

    abstract fun measurementDao(): MeasurementDao
}
