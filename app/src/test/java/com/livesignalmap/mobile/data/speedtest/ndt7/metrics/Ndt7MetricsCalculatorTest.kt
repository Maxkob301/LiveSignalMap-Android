package com.livesignalmap.mobile.data.speedtest.ndt7.metrics

import com.livesignalmap.mobile.data.speedtest.ndt7.model.Ndt7AppInfo
import com.livesignalmap.mobile.data.speedtest.ndt7.model.Ndt7TcpInfo
import org.junit.Assert
import org.junit.Test

class Ndt7MetricsCalculatorTest {

    @Test
    fun calculatesSpeedCorrectly() {
        val result = Ndt7MetricsCalculator.calculateSpeedMbps(
            numBytes = 50_000_000L,
            elapsedTimeMicros = 5_000_000L
        )

        Assert.assertEquals(80.0, requireNotNull(result), 0.000001)
    }

    @Test
    fun preservesFractionalSpeed() {
        val result = Ndt7MetricsCalculator.calculateSpeedMbps(
            numBytes = 100_000L,
            elapsedTimeMicros = 1_000_000L
        )

        Assert.assertEquals(0.8, requireNotNull(result), 0.000001)
    }

    @Test
    fun zeroBytesReturnsZeroSpeed() {
        val result = Ndt7MetricsCalculator.calculateSpeedMbps(
            numBytes = 0L,
            elapsedTimeMicros = 1_000_000L
        )

        Assert.assertEquals(0.0, requireNotNull(result), 0.000001)
    }

    @Test
    fun negativeBytesReturnsNull() {
        val result = Ndt7MetricsCalculator.calculateSpeedMbps(
            numBytes = -100L,
            elapsedTimeMicros = 1_000_000L
        )

        Assert.assertNull(result)
    }

    @Test
    fun zeroElapsedTimeReturnsNull() {
        val result = Ndt7MetricsCalculator.calculateSpeedMbps(
            numBytes = 1_000_000L,
            elapsedTimeMicros = 0L
        )

        Assert.assertNull(result)
    }

    @Test
    fun negativeElapsedTimeReturnsNull() {
        val result = Ndt7MetricsCalculator.calculateSpeedMbps(
            numBytes = 1_000_000L,
            elapsedTimeMicros = -100L
        )

        Assert.assertNull(result)
    }

    @Test
    fun largeByteCountDoesNotOverflow() {
        val result = Ndt7MetricsCalculator.calculateSpeedMbps(
            numBytes = Long.MAX_VALUE,
            elapsedTimeMicros = Long.MAX_VALUE
        )

        Assert.assertEquals(8.0, requireNotNull(result), 0.000001)
    }

    @Test
    fun calculatesSpeedFromAppInfo() {
        val appInfo = Ndt7AppInfo(
            elapsedTimeMicros = 5_000_000L,
            numBytes = 50_000_000L
        )

        val result =
            Ndt7MetricsCalculator.calculateSpeedMbps(appInfo)

        Assert.assertEquals(80.0, requireNotNull(result), 0.000001)
    }

    @Test
    fun missingAppInfoReturnsNull() {
        val result =
            Ndt7MetricsCalculator.calculateSpeedMbps(null)

        Assert.assertNull(result)
    }

    @Test
    fun missingAppInfoFieldsReturnNull() {
        val cases = listOf(
            Ndt7AppInfo(
                elapsedTimeMicros = null,
                numBytes = 1_000_000L
            ),
            Ndt7AppInfo(
                elapsedTimeMicros = 1_000_000L,
                numBytes = null
            ),
            Ndt7AppInfo(
                elapsedTimeMicros = null,
                numBytes = null
            )
        )

        for (appInfo in cases) {
            Assert.assertNull(
                Ndt7MetricsCalculator.calculateSpeedMbps(appInfo)
            )
        }
    }

    @Test
    fun calculatesLatencyCorrectly() {
        val tcpInfo = Ndt7TcpInfo(
            minRttMicros = 18_000L,
            rttMicros = 24_000L
        )

        val result =
            Ndt7MetricsCalculator.calculateLatencyMs(tcpInfo)

        Assert.assertEquals(18.0, requireNotNull(result), 0.000001)
    }

    @Test
    fun preservesSubMillisecondLatency() {
        val tcpInfo = Ndt7TcpInfo(
            minRttMicros = 750L,
            rttMicros = 1_000L
        )

        val result =
            Ndt7MetricsCalculator.calculateLatencyMs(tcpInfo)

        Assert.assertEquals(0.75, requireNotNull(result), 0.000001)
    }

    @Test
    fun missingTcpInfoReturnsNull() {
        val result =
            Ndt7MetricsCalculator.calculateLatencyMs(null)

        Assert.assertNull(result)
    }

    @Test
    fun missingMinRttDoesNotUseRttAsFallback() {
        val tcpInfo = Ndt7TcpInfo(
            minRttMicros = null,
            rttMicros = 24_000L
        )

        Assert.assertNull(
            Ndt7MetricsCalculator.calculateLatencyMs(tcpInfo)
        )
    }

    @Test
    fun nonPositiveMinRttReturnsNull() {
        val values = listOf(0L, -100L)

        for (value in values) {
            val tcpInfo = Ndt7TcpInfo(
                minRttMicros = value,
                rttMicros = 24_000L
            )

            Assert.assertNull(
                Ndt7MetricsCalculator.calculateLatencyMs(tcpInfo)
            )
        }
    }
}