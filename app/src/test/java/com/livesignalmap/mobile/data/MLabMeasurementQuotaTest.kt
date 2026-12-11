package com.livesignalmap.mobile.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import java.time.Duration

class MLabMeasurementQuotaTest {
    private var boot = 5
    private var elapsed = 2_000L
    private var stored: String? = null

    private fun quota() = MLabMeasurementQuota(
        elapsedMillis = { elapsed },
        bootCount = boot,
        read = { stored },
        persist = { stored = it }
    )

    @Test
    fun allowsFortyStartsThenReleasesTheOldestAtTheExactBoundary() = runTest {
        val quota = quota()
        quota.reserve()
        elapsed += 1_000
        repeat(39) { quota.reserve() }
        assertEquals(Duration.ofHours(24).minusSeconds(1), blockedFor(quota))

        elapsed += Duration.ofHours(24).toMillis() - 1_001
        assertEquals(Duration.ofMillis(1), blockedFor(quota))
        elapsed++
        quota.reserve()
        assertEquals(Duration.ofSeconds(1), blockedFor(quota))
        assertEquals(42, stored!!.split(',').size)
    }

    @Test
    fun restoresTheSameWindowAfterApplicationRestart() = runTest {
        val first = quota()
        repeat(40) { first.reserve() }
        elapsed += Duration.ofHours(8).toMillis()
        assertEquals(Duration.ofHours(16), blockedFor(quota()))
    }

    @Test
    fun deviceRebootKeepsAgeAlreadyMeasuredAndUsesNewBootUptime() = runTest {
        val first = quota()
        first.reserve()
        elapsed += Duration.ofHours(6).toMillis()
        repeat(39) { first.reserve() }
        boot++
        elapsed = Duration.ofHours(2).toMillis()
        val restarted = quota()

        assertEquals(Duration.ofHours(16), blockedFor(restarted))
        elapsed += Duration.ofHours(16).toMillis()
        restarted.reserve()
        assertEquals(Duration.ofHours(6), blockedFor(restarted))
    }

    @Test
    fun concurrentReservationsCannotSpendTheSameSlot() = runBlocking {
        val quota = quota()
        val results = List(80) {
            async(Dispatchers.Default) { runCatching { quota.reserve() } }
        }.awaitAll()
        assertEquals(40, results.count { it.isSuccess })
        assertEquals(40, results.count { it.exceptionOrNull() is MLabMeasurementQuota.Exhausted })
    }

    @Test
    fun failureToPersistReservationPreventsCallingTheService() = runTest {
        var started = false
        val quota = MLabMeasurementQuota(persist = { error("Disk write failed") })
        val result = runCatching { quota.measure { started = true } }
        assertTrue(result.isFailure)
        assertFalse(started)
    }

    private suspend fun blockedFor(quota: MLabMeasurementQuota): Duration {
        val blocked = runCatching { quota.reserve() }.exceptionOrNull() as MLabMeasurementQuota.Exhausted
        return blocked.retryAfter
    }
}
