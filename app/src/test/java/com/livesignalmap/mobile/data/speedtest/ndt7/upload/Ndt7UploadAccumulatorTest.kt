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

    @Test
    fun calculatesUploadFromTcpInfoWithoutAppInfo() {
        val accumulator = Ndt7UploadAccumulator()

        accumulator.recordMeasurement(
            tcpMeasurement(
                bytes = 6278962L,
                elapsedTime = 10000611L,
                minRtt = 53148L
            )
        )

        val result = accumulator.buildResult()

        assertEquals(5.0228627, result.uploadMbps, 0.0001)
        assertEquals(53.148, requireNotNull(result.latencyMs), 0.001)
        assertEquals(6278962L, result.receivedBytes)
        assertEquals(10000611L, result.elapsedTimeMicros)
    }

    @Test
    fun prefersAppInfoWhenBothSourcesAreValid() {
        val accumulator = Ndt7UploadAccumulator()

        accumulator.recordMeasurement(
            Ndt7Measurement(
                appInfo = Ndt7AppInfo(
                    elapsedTimeMicros = 1000000L,
                    numBytes = 500000L
                ),
                tcpInfo = Ndt7TcpInfo(
                    minRttMicros = null,
                    rttMicros = null,
                    bytesReceived = 1000000L,
                    elapsedTimeMicros = 1000000L
                )
            )
        )

        val result = accumulator.buildResult()

        assertEquals(4.0, result.uploadMbps, 0.0001)
        assertEquals(500000L, result.receivedBytes)
    }

    @Test
    fun fallsBackToTcpInfoWhenAppInfoHasZeroBytes() {
        val accumulator = Ndt7UploadAccumulator()

        accumulator.recordMeasurement(
            Ndt7Measurement(
                appInfo = Ndt7AppInfo(
                    elapsedTimeMicros = 1000000L,
                    numBytes = 0L
                ),
                tcpInfo = Ndt7TcpInfo(
                    minRttMicros = null,
                    rttMicros = null,
                    bytesReceived = 1000000L,
                    elapsedTimeMicros = 1000000L
                )
            )
        )

        val result = accumulator.buildResult()

        assertEquals(8.0, result.uploadMbps, 0.0001)
        assertEquals(1000000L, result.receivedBytes)
    }

    @Test
    fun ignoresInvalidTcpStatistics() {
        val accumulator = Ndt7UploadAccumulator()

        accumulator.recordMeasurement(
            tcpMeasurement(1000000L, 1000000L)
        )

        accumulator.recordMeasurement(
            tcpMeasurement(-100L, 2000000L)
        )

        accumulator.recordMeasurement(
            tcpMeasurement(2000000L, -100L)
        )

        accumulator.recordMeasurement(
            tcpMeasurement(2000000L, 0L)
        )

        val result = accumulator.buildResult()

        assertEquals(8.0, result.uploadMbps, 0.0001)
        assertEquals(1000000L, result.receivedBytes)
        assertEquals(1000000L, result.elapsedTimeMicros)
    }

    @Test
    fun ignoresRegressingTcpByteCounter() {
        val accumulator = Ndt7UploadAccumulator()

        accumulator.recordMeasurement(
            tcpMeasurement(1000000L, 1000000L)
        )

        accumulator.recordMeasurement(
            tcpMeasurement(500000L, 2000000L)
        )

        val result = accumulator.buildResult()

        assertEquals(8.0, result.uploadMbps, 0.0001)
        assertEquals(1000000L, result.receivedBytes)
        assertEquals(1000000L, result.elapsedTimeMicros)
    }

    @Test
    fun ignoresRegressingTcpElapsedTime() {
        val accumulator = Ndt7UploadAccumulator()

        accumulator.recordMeasurement(
            tcpMeasurement(1000000L, 1000000L)
        )

        accumulator.recordMeasurement(
            tcpMeasurement(2000000L, 500000L)
        )

        val result = accumulator.buildResult()

        assertEquals(8.0, result.uploadMbps, 0.0001)
        assertEquals(1000000L, result.receivedBytes)
        assertEquals(1000000L, result.elapsedTimeMicros)
    }

    @Test
    fun usesLatestValidTcpSnapshot() {
        val accumulator = Ndt7UploadAccumulator()

        accumulator.recordMeasurement(
            tcpMeasurement(1000000L, 1000000L, 60000L)
        )

        accumulator.recordMeasurement(
            tcpMeasurement(3000000L, 2000000L, 50000L)
        )

        accumulator.recordMeasurement(
            tcpMeasurement(5000000L, 4000000L, 55000L)
        )

        val result = accumulator.buildResult()

        assertEquals(10.0, result.uploadMbps, 0.0001)
        assertEquals(50.0, requireNotNull(result.latencyMs), 0.001)
        assertEquals(5000000L, result.receivedBytes)
        assertEquals(4000000L, result.elapsedTimeMicros)
    }

    @Test(expected = IOException::class)
    fun doesNotCombineIncompleteStatisticsFromDifferentSources() {
        val accumulator = Ndt7UploadAccumulator()

        accumulator.recordMeasurement(
            Ndt7Measurement(
                appInfo = Ndt7AppInfo(
                    elapsedTimeMicros = null,
                    numBytes = 1000000L
                ),
                tcpInfo = Ndt7TcpInfo(
                    minRttMicros = null,
                    rttMicros = null,
                    bytesReceived = null,
                    elapsedTimeMicros = 1000000L
                )
            )
        )

        accumulator.buildResult()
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
    private fun tcpMeasurement(
        bytes: Long?,
        elapsedTime: Long?,
        minRtt: Long? = null
    ): Ndt7Measurement {
        return Ndt7Measurement(
            appInfo = null,
            tcpInfo = Ndt7TcpInfo(
                minRttMicros = minRtt,
                rttMicros = null,
                bytesReceived = bytes,
                elapsedTimeMicros = elapsedTime
            )
        )
    }
}