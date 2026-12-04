package com.livesignalmap.mobile.data.local

import androidx.room.TypeConverter
import com.livesignalmap.mobile.domain.model.MeasurementSyncStatus

class MeasurementSyncStatusConverter {
    @TypeConverter
    fun fromStorage(value: String): MeasurementSyncStatus =
        MeasurementSyncStatus.entries.firstOrNull { it.name == value }
            ?: MeasurementSyncStatus.LOCAL_ONLY

    @TypeConverter
    fun toStorage(status: MeasurementSyncStatus): String = status.name
}
