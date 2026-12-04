package com.livesignalmap.mobile.data.repository

import com.livesignalmap.mobile.domain.model.LiveSignalMeasurementResult
import com.livesignalmap.mobile.domain.model.CampusLocationStatus
import com.livesignalmap.mobile.domain.model.LocalOnlyReason
import com.livesignalmap.mobile.domain.model.MeasurementMetadata
import com.livesignalmap.mobile.domain.model.MeasurementSyncStatus
import com.livesignalmap.mobile.domain.model.NetworkTransport
import com.livesignalmap.mobile.domain.model.SpeedTestResult
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant

class MeasurementEntityMapperTest {
    private val wifi = LiveSignalMeasurementResult(
        speedTest = SpeedTestResult(downloadMbps = 10_000.0, uploadMbps = 0.0, latencyMs = null),
        transport = NetworkTransport.WIFI,
        metadata = MeasurementMetadata(bssid = "aa:bb:cc:dd:ee:ff"),
        auditoriumId = null,
        startedAt = Instant.EPOCH,
        campusLocationStatus = CampusLocationStatus.INSIDE,
        campusLocationReason = null
    )

    @Test
    fun wifiWithBoundarySpeedsNeedsNeitherAuditoriumNorRssiNorLatency() {
        assertEquals(MeasurementSyncStatus.PENDING, wifi.toMeasurementEntity("wifi").syncStatus)
    }

    @Test
    fun speedsOutsideBackendRangeOrNonFiniteStayLocal() {
        for (invalid in listOf(-0.1, 10_000.1, Double.NaN, Double.POSITIVE_INFINITY)) {
            assertEquals(
                MeasurementSyncStatus.LOCAL_ONLY,
                wifi.copy(speedTest = wifi.speedTest.copy(downloadMbps = invalid))
                    .toMeasurementEntity("invalid-download").syncStatus
            )
            assertEquals(
                MeasurementSyncStatus.LOCAL_ONLY,
                wifi.copy(speedTest = wifi.speedTest.copy(uploadMbps = invalid))
                    .toMeasurementEntity("invalid-upload").syncStatus
            )
        }
    }

    @Test
    fun mobileRequiresBothOperatorWithinContractAndAuditorium() {
        val mobile = wifi.copy(transport = NetworkTransport.CELLULAR, auditoriumId = 42L)
        for (operator in listOf(null, " ", "A".repeat(65))) {
            assertEquals(
                MeasurementSyncStatus.LOCAL_ONLY,
                mobile.copy(metadata = MeasurementMetadata(operator = operator))
                    .toMeasurementEntity("mobile").syncStatus
            )
        }
    }

    @Test
    fun unknownLocationTakesPriorityOverValidMetadata() {
        val measurement = wifi.copy(
            campusLocationStatus = CampusLocationStatus.UNKNOWN,
            campusLocationReason = LocalOnlyReason.LOCATION_TIMEOUT
        ).toMeasurementEntity("wifi")

        assertEquals(MeasurementSyncStatus.LOCAL_ONLY, measurement.syncStatus)
        assertEquals(LocalOnlyReason.LOCATION_TIMEOUT, measurement.localOnlyReason)
    }
}
