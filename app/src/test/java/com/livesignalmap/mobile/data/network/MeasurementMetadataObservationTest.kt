package com.livesignalmap.mobile.data.network

import com.livesignalmap.mobile.domain.model.MeasurementMetadata
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MeasurementMetadataObservationTest {
    @Test
    fun normalizesValidBssidAndRejectsMaskedOrInvalidValues() {
        assertEquals(
            "aa:bb:cc:dd:ee:ff",
            MeasurementMetadataObservation.normalizeBssid("Aa:BB:Cc:DD:eE:Ff")
        )
        for (invalid in listOf(null, "", "02:00:00:00:00:00", "00:00:00:00:00:00", "AA-BB-CC-DD-EE-FF", "invalid")) {
            assertNull(MeasurementMetadataObservation.normalizeBssid(invalid))
        }
    }

    @Test
    fun keepsAvailableRssiWhenBssidWasNeverVisible() {
        val observation = MeasurementMetadataObservation()
        observation.recordWifi("02:00:00:00:00:00", -65)
        observation.captureInitial()
        observation.recordWifi("02:00:00:00:00:00", -70)

        assertEquals(MeasurementMetadata(rssi = -65), observation.verify())
    }

    @Test
    fun dropsWifiMetadataWhenPreviouslyVisibleBssidBecomesUnavailable() {
        val observation = MeasurementMetadataObservation()
        observation.recordWifi("aa:bb:cc:dd:ee:ff", -65)
        observation.captureInitial()
        observation.recordWifi(null, -70)

        assertEquals(MeasurementMetadata(), observation.verify())
    }

    @Test
    fun dropsUnavailableSignalWithoutLosingVerifiedBssid() {
        val observation = MeasurementMetadataObservation()
        observation.recordWifi("aa:bb:cc:dd:ee:ff", -65)
        observation.captureInitial()
        observation.recordWifi("aa:bb:cc:dd:ee:ff", -127)

        assertEquals(MeasurementMetadata(bssid = "aa:bb:cc:dd:ee:ff"), observation.verify())
    }

    @Test
    fun dropsOperatorWhenSubscriptionCanNoLongerBeConfirmed() {
        val observation = MeasurementMetadataObservation()
        observation.recordMobile(7, "MTS")
        observation.captureInitial()
        observation.recordMobile(null, null)

        assertEquals(MeasurementMetadata(), observation.verify())
    }
}
