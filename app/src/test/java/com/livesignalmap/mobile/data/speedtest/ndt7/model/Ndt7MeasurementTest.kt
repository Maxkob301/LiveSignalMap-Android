package com.livesignalmap.mobile.data.speedtest.ndt7.model

import com.google.gson.Gson
import org.junit.Assert.*
import org.junit.Test

class Ndt7MeasurementTest {

    private val gson = Gson()

    @Test
    fun deserializesTcpInfoWithoutAppInfo() {
        val json = """
            {
                "TCPInfo": {
                    "BytesReceived": 6278962,
                    "ElapsedTime": 10000611,
                    "MinRTT": 53148
                }
            }
        """.trimIndent()

        val measurement = gson.fromJson(
            json,
            Ndt7Measurement::class.java
        )

        assertNull(measurement.appInfo)

        val tcpInfo = requireNotNull(measurement.tcpInfo)

        assertEquals(6278962L, tcpInfo.bytesReceived)
        assertEquals(10000611L, tcpInfo.elapsedTimeMicros)
        assertEquals(53148L, tcpInfo.minRttMicros)
        assertNull(tcpInfo.rttMicros)
    }

    @Test
    fun deserializesMeasurementWithBothStatistics() {
        val json = """
            {
                "AppInfo": {
                    "NumBytes": 6000000,
                    "ElapsedTime": 10000000
                },
                "TCPInfo": {
                    "BytesReceived": 6278962,
                    "ElapsedTime": 10000611,
                    "MinRTT": 53148,
                    "RTT": 65000
                }
            }
        """.trimIndent()

        val measurement = gson.fromJson(
            json,
            Ndt7Measurement::class.java
        )

        val appInfo = requireNotNull(measurement.appInfo)
        val tcpInfo = requireNotNull(measurement.tcpInfo)

        assertEquals(6000000L, appInfo.numBytes)
        assertEquals(10000000L, appInfo.elapsedTimeMicros)

        assertEquals(6278962L, tcpInfo.bytesReceived)
        assertEquals(10000611L, tcpInfo.elapsedTimeMicros)
        assertEquals(53148L, tcpInfo.minRttMicros)
        assertEquals(65000L, tcpInfo.rttMicros)
    }

    @Test
    fun missingTcpInfoFieldsRemainNull() {
        val json = """
            {
                "TCPInfo": {
                    "MinRTT": 53148
                }
            }
        """.trimIndent()

        val measurement = gson.fromJson(
            json,
            Ndt7Measurement::class.java
        )

        val tcpInfo = requireNotNull(measurement.tcpInfo)

        assertEquals(53148L, tcpInfo.minRttMicros)
        assertNull(tcpInfo.rttMicros)
        assertNull(tcpInfo.bytesReceived)
        assertNull(tcpInfo.elapsedTimeMicros)
    }

    @Test
    fun missingStatisticsRemainNull() {
        val measurement = gson.fromJson(
            "{}",
            Ndt7Measurement::class.java
        )

        assertNull(measurement.appInfo)
        assertNull(measurement.tcpInfo)
    }
}