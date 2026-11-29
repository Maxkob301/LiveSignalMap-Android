package com.livesignalmap.mobile.data.speedtest.ndt7.download

import com.livesignalmap.mobile.data.speedtest.ndt7.MonotonicClock
import com.livesignalmap.mobile.data.speedtest.ndt7.model.Ndt7Measurement
import com.livesignalmap.mobile.data.speedtest.ndt7.model.Ndt7TcpInfo
import org.junit.Assert
import org.junit.Before
import org.junit.Test
import java.io.IOException

class Ndt7DownloadAccumulatorTest {

    private lateinit var clock: FakeMonotonicClock
    private lateinit var accumulator: Ndt7DownloadAccumulator

    @Before
    fun setUp() {
        clock = FakeMonotonicClock()

        accumulator = Ndt7DownloadAccumulator(
            clock = clock
        )
    }

    @Test
    fun calculatesDownloadSpeedCorrectly() {
        accumulator.recordBytes(50_000_000)

        clock.advanceMicros(5_000_000L)

        val result = accumulator.buildResult()

        Assert.assertEquals(80.0, result.downloadMbps, 0.000001)
        Assert.assertEquals(50_000_000L, result.receivedBytes)
        Assert.assertEquals(5_000_000L, result.elapsedTimeMicros)
    }

    @Test
    fun accumulatesMultipleBinaryMessages() {
        accumulator.recordBytes(10_000_000)
        accumulator.recordBytes(15_000_000)
        accumulator.recordBytes(25_000_000)

        clock.advanceMicros(5_000_000L)

        val result = accumulator.buildResult()

        Assert.assertEquals(50_000_000L, result.receivedBytes)
        Assert.assertEquals(80.0, result.downloadMbps, 0.000001)
    }

    @Test
    fun supportsByteCountGreaterThanIntMaxValue() {
        accumulator.recordBytes(Int.MAX_VALUE)
        accumulator.recordBytes(Int.MAX_VALUE)

        clock.advanceMicros(10_000_000L)

        val result = accumulator.buildResult()

        Assert.assertEquals(
            4_294_967_294L,
            result.receivedBytes
        )

        Assert.assertEquals(
            3435.9738352,
            result.downloadMbps,
            0.000001
        )
    }

    @Test
    fun zeroByteMessageDoesNotChangeResult() {
        accumulator.recordBytes(1_000_000)
        accumulator.recordBytes(0)

        clock.advanceMicros(1_000_000L)

        val result = accumulator.buildResult()

        Assert.assertEquals(1_000_000L, result.receivedBytes)
        Assert.assertEquals(8.0, result.downloadMbps, 0.000001)
    }

    @Test
    fun negativeByteCountIsRejected() {
        Assert.assertThrows(
            IllegalArgumentException::class.java
        ) {
            accumulator.recordBytes(-1)
        }
    }

    @Test
    fun emptyMeasurementThrowsException() {
        clock.advanceMicros(5_000_000L)

        val exception = Assert.assertThrows(
            IOException::class.java
        ) {
            accumulator.buildResult()
        }

        Assert.assertEquals(
            "No download data received",
            exception.message
        )
    }

    @Test
    fun zeroDurationThrowsException() {
        accumulator.recordBytes(1_000_000)

        val exception = Assert.assertThrows(
            IOException::class.java
        ) {
            accumulator.buildResult()
        }

        Assert.assertEquals(
            "Invalid download measurement duration",
            exception.message
        )
    }

    @Test
    fun measurementWithoutTcpInfoReturnsNullLatency() {
        accumulator.recordBytes(1_000_000)

        clock.advanceMicros(1_000_000L)

        val result = accumulator.buildResult()

        Assert.assertNull(result.latencyMs)
    }

    @Test
    fun recordsValidLatency() {
        accumulator.recordMeasurement(
            createMeasurement(18_000L)
        )

        accumulator.recordBytes(1_000_000)

        clock.advanceMicros(1_000_000L)

        val result = accumulator.buildResult()

        Assert.assertEquals(
            18.0,
            requireNotNull(result.latencyMs),
            0.000001
        )
    }

    @Test
    fun retainsMinimumLatency() {
        accumulator.recordMeasurement(
            createMeasurement(24_000L)
        )

        accumulator.recordMeasurement(
            createMeasurement(16_000L)
        )

        accumulator.recordMeasurement(
            createMeasurement(19_000L)
        )

        accumulator.recordBytes(1_000_000)

        clock.advanceMicros(1_000_000L)

        val result = accumulator.buildResult()

        Assert.assertEquals(
            16.0,
            requireNotNull(result.latencyMs),
            0.000001
        )
    }

    @Test
    fun invalidLatencyDoesNotOverwriteValidLatency() {
        accumulator.recordMeasurement(
            createMeasurement(18_000L)
        )

        accumulator.recordMeasurement(
            createMeasurement(null)
        )

        accumulator.recordMeasurement(
            createMeasurement(0L)
        )

        accumulator.recordMeasurement(
            createMeasurement(-100L)
        )

        accumulator.recordMeasurement(
            Ndt7Measurement(
                appInfo = null,
                tcpInfo = null
            )
        )

        accumulator.recordBytes(1_000_000)

        clock.advanceMicros(1_000_000L)

        val result = accumulator.buildResult()

        Assert.assertEquals(
            18.0,
            requireNotNull(result.latencyMs),
            0.000001
        )
    }

    @Test
    fun separateAccumulatorsDoNotShareState() {
        val secondAccumulator =
            Ndt7DownloadAccumulator(clock)

        accumulator.recordBytes(10_000_000)

        accumulator.recordMeasurement(
            createMeasurement(18_000L)
        )

        secondAccumulator.recordBytes(5_000_000)

        clock.advanceMicros(1_000_000L)

        val firstResult = accumulator.buildResult()
        val secondResult = secondAccumulator.buildResult()

        Assert.assertEquals(
            10_000_000L,
            firstResult.receivedBytes
        )

        Assert.assertEquals(
            5_000_000L,
            secondResult.receivedBytes
        )

        Assert.assertEquals(
            80.0,
            firstResult.downloadMbps,
            0.000001
        )

        Assert.assertEquals(
            40.0,
            secondResult.downloadMbps,
            0.000001
        )

        Assert.assertNull(secondResult.latencyMs)
    }

    @Test
    fun elapsedTimeIsMeasuredRelativeToCreation() {
        clock.advanceMicros(100_000_000L)

        val newAccumulator =
            Ndt7DownloadAccumulator(clock)

        newAccumulator.recordBytes(50_000_000)

        clock.advanceMicros(5_000_000L)

        val result = newAccumulator.buildResult()

        Assert.assertEquals(
            5_000_000L,
            result.elapsedTimeMicros
        )

        Assert.assertEquals(
            80.0,
            result.downloadMbps,
            0.000001
        )
    }

    private fun createMeasurement(
        minRttMicros: Long?
    ): Ndt7Measurement {
        return Ndt7Measurement(
            appInfo = null,
            tcpInfo = Ndt7TcpInfo(
                minRttMicros = minRttMicros,
                rttMicros = null
            )
        )
    }

    private class FakeMonotonicClock : MonotonicClock {

        private var currentNanos = 0L

        override fun nowNanos(): Long {
            return currentNanos
        }

        fun advanceMicros(micros: Long) {
            require(micros >= 0)

            currentNanos += micros * 1000L
        }
    }
}