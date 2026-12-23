package com.livesignalmap.mobile.data

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.time.Duration
import java.util.concurrent.TimeUnit
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext

class MLabMeasurementQuota(
    private val elapsedMillis: () -> Long = { TimeUnit.NANOSECONDS.toMillis(System.nanoTime()) },
    private val bootCount: Int? = null,
    private val read: () -> String? = { null },
    private val persist: (String) -> Unit = {},
    private val io: CoroutineContext = EmptyCoroutineContext
) {
    private var starts: List<Long>? = null

    internal suspend fun <T> measure(start: suspend () -> T): T = measure({}, start)

    internal suspend fun <T> measure(beforeReserve: () -> Unit, start: suspend () -> T): T = withContext(io) {
        reserve(beforeReserve)
        start()
    }

    internal suspend fun reserve(beforeReserve: () -> Unit = {}) {
        val context = currentCoroutineContext()
        synchronized(this) {
            context.ensureActive()
            val now = elapsedMillis()
            val active = (starts ?: restore(now)).filter { now - it < WINDOW_MILLIS }
            if (active.size >= LIMIT) {
                starts = active
                val wait = WINDOW_MILLIS - (now - active.first())
                throw Exhausted(Duration.ofMillis(wait))
            }

            val updated = active + now
            beforeReserve()
            context.ensureActive()
            persist((listOf(bootCount?.toLong() ?: UNKNOWN_BOOT, now) + updated).joinToString(","))
            starts = updated
        }
    }

    private fun restore(now: Long): List<Long> {
        val raw = read() ?: return emptyList()
        val values = raw.split(',').map(String::toLong)
        val savedBoot = values[0]
        val savedAt = values[1]
        // After reboot only elapsed time on the new boot can be verified.
        val shift = when {
            bootCount == null || savedBoot == UNKNOWN_BOOT -> now - savedAt
            savedBoot != bootCount.toLong() -> -savedAt
            now < savedAt -> now - savedAt
            else -> 0L
        }
        return values.drop(2).map { it + shift }
    }

    internal class Exhausted(val retryAfter: Duration) : Exception()

    private companion object {
        const val LIMIT = 40
        const val UNKNOWN_BOOT = -1L
        val WINDOW_MILLIS = Duration.ofHours(24).toMillis()
    }
}
