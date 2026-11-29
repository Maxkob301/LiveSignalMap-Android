package com.livesignalmap.mobile.data.speedtest.ndt7.upload

import com.livesignalmap.mobile.data.speedtest.ndt7.metrics.MetricsCalculator
import com.livesignalmap.mobile.data.speedtest.ndt7.model.Ndt7AppInfo
import com.livesignalmap.mobile.data.speedtest.ndt7.model.Ndt7Measurement
import com.livesignalmap.mobile.data.speedtest.ndt7.model.Ndt7TcpInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import java.io.IOException

class Ndt7UploadAccumulatorTest {

    private lateinit var accumulator: Ndt7UploadAccumulator

    @Before
    fun setUp() {
        accumulator = Ndt7UploadAccumulator()
    }

    @Test
    fun calculatesUploadSpeedCorrectly() {
        accumulator.recordMeasurement(
            measurement(1_000_000L, 1_000_000L)
        )

        val result = accumulator.buildResult()

        assertEquals(8.0, result.uploadMbps, 0.000001)
        assertEquals(1_000_000L, result.receivedBytes)
        assertEquals(1_000_000L, result.elapsedTimeMicros)
    }

    @Test
    fun latestValidStatisticsAreUsed() {
        accumulator.recordMeasurement(
            measurement(1_000_000L, 1_000_000L)
        )

        accumulator.recordMeasurement(
            measurement(3_000_000L, 2_000_000L)
        )

        val result = accumulator.buildResult()

        assertEquals(12.0, result.uploadMbps, 0.000001)
        assertEquals(3_000_000L, result.receivedBytes)
        assertEquals(2_000_000L, result.elapsedTimeMicros)
    }

    @Test
    fun duplicateStatisticsAreNotAccumulated() {
        val message = measurement(
            1_000_000L,
            1_000_000L
        )

        accumulator.recordMeasurement(message)
        accumulator.recordMeasurement(message)

        assertOriginalStatistics()
    }

    @Test
    fun decreasingElapsedTimeIsIgnored() {
        recordInitialStatistics()

        accumulator.recordMeasurement(
            measurement(2_000_000L, 500_000L)
        )

        assertOriginalStatistics()
    }

    @Test
    fun decreasingByteCountIsIgnored() {
        recordInitialStatistics()

        accumulator.recordMeasurement(
            measurement(500_000L, 2_000_000L)
        )

        assertOriginalStatistics()
    }

    @Test
    fun negativeByteCountIsIgnored() {
        recordInitialStatistics()

        accumulator.recordMeasurement(
            measurement(-1L, 2_000_000L)
        )

        assertOriginalStatistics()
    }

    @Test
    fun zeroElapsedTimeIsIgnored() {
        recordInitialStatistics()

        accumulator.recordMeasurement(
            measurement(2_000_000L, 0L)
        )

        assertOriginalStatistics()
    }

    @Test
    fun negativeElapsedTimeIsIgnored() {
        recordInitialStatistics()

        accumulator.recordMeasurement(
            measurement(2_000_000L, -1L)
        )

        assertOriginalStatistics()
    }

    @Test
    fun missingAppInfoDoesNotOverwriteStatistics() {
        recordInitialStatistics()

        accumulator.recordMeasurement(
            Ndt7Measurement(
                appInfo = null,
                tcpInfo = null
            )
        )

        assertOriginalStatistics()
    }

    @Test
    fun missingAppInfoFieldsAreIgnored() {
        recordInitialStatistics()

        accumulator.recordMeasurement(
            measurement(null, 2_000_000L)
        )

        assertOriginalStatistics()

        accumulator.recordMeasurement(
            measurement(2_000_000L, null)
        )

        assertOriginalStatistics()

        accumulator.recordMeasurement(
            measurement(null, null)
        )

        assertOriginalStatistics()
    }

    @Test
    fun emptyMeasurementThrowsException() {
        assertThrows(IOException::class.java) {
            accumulator.buildResult()
        }
    }

    @Test
    fun zeroReceivedBytesThrowsException() {
        accumulator.recordMeasurement(
            measurement(0L, 1_000_000L)
        )

        assertThrows(IOException::class.java) {
            accumulator.buildResult()
        }
    }

    @Test
    fun missingTcpInfoReturnsNullLatency() {
        recordInitialStatistics()

        assertNull(accumulator.buildResult().latencyMs)
    }

    @Test
    fun recordsValidLatency() {
        accumulator.recordMeasurement(
            measurement(
                numBytes = 1_000_000L,
                elapsedTimeMicros = 1_000_000L,
                minRttMicros = 18_500L
            )
        )

        assertEquals(
            18.5,
            accumulator.buildResult().latencyMs!!,
            0.000001
        )
    }

    @Test
    fun retainsMinimumLatency() {
        accumulator.recordMeasurement(
            measurement(1_000_000L, 1_000_000L, 24_000L)
        )

        accumulator.recordMeasurement(
            measurement(2_000_000L, 2_000_000L, 16_000L)
        )

        accumulator.recordMeasurement(
            measurement(3_000_000L, 3_000_000L, 19_000L)
        )

        assertEquals(
            16.0,
            accumulator.buildResult().latencyMs!!,
            0.000001
        )
    }

    @Test
    fun invalidLatencyDoesNotOverwriteValidLatency() {
        accumulator.recordMeasurement(
            measurement(1_000_000L, 1_000_000L, 18_000L)
        )

        accumulator.recordMeasurement(
            measurement(2_000_000L, 2_000_000L, 0L)
        )

        accumulator.recordMeasurement(
            measurement(3_000_000L, 3_000_000L, -1L)
        )

        accumulator.recordMeasurement(
            measurement(4_000_000L, 4_000_000L)
        )

        assertEquals(
            18.0,
            accumulator.buildResult().latencyMs!!,
            0.000001
        )
    }

    @Test
    fun latencyIsRecordedWithoutAppInfo() {
        recordInitialStatistics()

        accumulator.recordMeasurement(
            Ndt7Measurement(
                appInfo = null,
                tcpInfo = Ndt7TcpInfo(
                    minRttMicros = 15_000L,
                    rttMicros = null
                )
            )
        )

        assertOriginalStatistics()

        assertEquals(
            15.0,
            accumulator.buildResult().latencyMs!!,
            0.000001
        )
    }

    @Test
    fun separateAccumulatorsDoNotShareState() {
        val secondAccumulator = Ndt7UploadAccumulator()

        accumulator.recordMeasurement(
            measurement(1_000_000L, 1_000_000L, 18_000L)
        )

        secondAccumulator.recordMeasurement(
            measurement(500_000L, 1_000_000L, 32_000L)
        )

        val firstResult = accumulator.buildResult()
        val secondResult = secondAccumulator.buildResult()

        assertEquals(8.0, firstResult.uploadMbps, 0.000001)
        assertEquals(4.0, secondResult.uploadMbps, 0.000001)

        assertEquals(1_000_000L, firstResult.receivedBytes)
        assertEquals(500_000L, secondResult.receivedBytes)

        assertEquals(18.0, firstResult.latencyMs!!, 0.000001)
        assertEquals(32.0, secondResult.latencyMs!!, 0.000001)
    }

    @Test
    fun injectedMetricsCalculatorIsUsed() {
        val customCalculator = object : MetricsCalculator {

            override fun calculateSpeedMbps(
                numBytes: Long,
                elapsedTimeMicros: Long
            ): Double? {
                return 42.0
            }

            override fun calculateLatencyFromMicros(
                minRttMicros: Long?
            ): Double? {
                return 7.0
            }
        }

        val customAccumulator = Ndt7UploadAccumulator(
            metricsCalculator = customCalculator
        )

        customAccumulator.recordMeasurement(
            measurement(1_000_000L, 1_000_000L, 18_000L)
        )

        val result = customAccumulator.buildResult()

        assertEquals(42.0, result.uploadMbps, 0.000001)
        assertEquals(7.0, result.latencyMs!!, 0.000001)

        assertEquals(1_000_000L, result.receivedBytes)
        assertEquals(1_000_000L, result.elapsedTimeMicros)
    }

    private fun recordInitialStatistics() {
        accumulator.recordMeasurement(
            measurement(1_000_000L, 1_000_000L)
        )
    }

    private fun assertOriginalStatistics() {
        val result = accumulator.buildResult()

        assertEquals(8.0, result.uploadMbps, 0.000001)
        assertEquals(1_000_000L, result.receivedBytes)
        assertEquals(1_000_000L, result.elapsedTimeMicros)
    }

    private fun measurement(
        numBytes: Long?,
        elapsedTimeMicros: Long?,
        minRttMicros: Long? = null
    ): Ndt7Measurement {
        return Ndt7Measurement(
            appInfo = Ndt7AppInfo(
                elapsedTimeMicros = elapsedTimeMicros,
                numBytes = numBytes
            ),
            tcpInfo = minRttMicros?.let {
                Ndt7TcpInfo(
                    minRttMicros = it,
                    rttMicros = null
                )
            }
        )
    }
}