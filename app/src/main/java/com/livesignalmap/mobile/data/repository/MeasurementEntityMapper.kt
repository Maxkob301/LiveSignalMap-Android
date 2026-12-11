package com.livesignalmap.mobile.data.repository

import com.livesignalmap.mobile.data.local.entity.MeasurementEntity
import com.livesignalmap.mobile.data.network.MeasurementMetadataObservation
import com.livesignalmap.mobile.domain.model.LiveSignalMeasurementResult
import com.livesignalmap.mobile.domain.model.CampusLocationStatus
import com.livesignalmap.mobile.domain.model.LocalOnlyReason
import com.livesignalmap.mobile.domain.model.MeasurementSyncStatus
import com.livesignalmap.mobile.domain.model.NetworkTransport

internal fun LiveSignalMeasurementResult.toMeasurementEntity(
    id: String,
    allowServerSubmission: Boolean = true
): MeasurementEntity {
    val bssid = MeasurementMetadataObservation.normalizeBssid(metadata.bssid)
    val operator = metadata.operator?.trim()?.takeIf { it.isNotEmpty() }
    val hasRequiredMetadata = when (transport) {
        NetworkTransport.WIFI -> bssid != null
        NetworkTransport.CELLULAR -> operator != null && operator.length <= 64 && auditoriumId != null
        else -> false
    }
    val validSpeeds = speedTest.downloadMbps in 0.0..10_000.0 &&
        speedTest.uploadMbps in 0.0..10_000.0
    val reason = when {
        !allowServerSubmission -> LocalOnlyReason.DEMO_MODE
        campusLocationStatus == CampusLocationStatus.OUTSIDE -> LocalOnlyReason.OUTSIDE_CAMPUS
        campusLocationStatus != CampusLocationStatus.INSIDE ->
            campusLocationReason ?: LocalOnlyReason.LOCATION_UNAVAILABLE
        !validSpeeds -> LocalOnlyReason.INVALID_SPEEDS
        !hasRequiredMetadata -> LocalOnlyReason.NETWORK_METADATA
        else -> null
    }
    val status = if (reason == null) {
        MeasurementSyncStatus.PENDING
    } else {
        MeasurementSyncStatus.LOCAL_ONLY
    }

    return MeasurementEntity(
        id = id,
        networkType = if (transport == NetworkTransport.CELLULAR) "MOBILE" else transport.name,
        downloadSpeed = speedTest.downloadMbps,
        uploadSpeed = speedTest.uploadMbps,
        latencyMs = speedTest.latencyMs,
        bssid = bssid,
        rssi = metadata.rssi,
        operator = operator,
        auditoriumId = auditoriumId,
        createdAt = startedAt.toEpochMilli(),
        syncStatus = status,
        capturedByApp = true,
        campusLocationStatus = campusLocationStatus,
        localOnlyReason = reason
    )
}
