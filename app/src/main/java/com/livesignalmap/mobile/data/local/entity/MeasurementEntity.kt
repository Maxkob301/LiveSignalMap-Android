package com.livesignalmap.mobile.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey
import com.livesignalmap.mobile.domain.model.MeasurementSyncStatus
import com.livesignalmap.mobile.domain.model.CampusLocationStatus
import com.livesignalmap.mobile.domain.model.LocalOnlyReason

@Entity(tableName = "measurements")
data class MeasurementEntity(
    @PrimaryKey
    val id: String,
    val networkType: String,
    val downloadSpeed: Double,
    val uploadSpeed: Double,
    val latencyMs: Double?,
    val bssid: String?,
    val rssi: Int?,
    val operator: String?,
    val auditoriumId: Long?,
    val createdAt: Long,
    val syncStatus: MeasurementSyncStatus,
    @ColumnInfo(defaultValue = "0")
    val capturedByApp: Boolean = false,
    val campusLocationStatus: CampusLocationStatus? = null,
    val localOnlyReason: LocalOnlyReason? = null
)
