package com.livesignalmap.mobile.data.sync

import com.livesignalmap.mobile.data.local.dao.MeasurementSyncDao
import com.livesignalmap.mobile.data.local.entity.MeasurementEntity
import com.livesignalmap.mobile.domain.model.MeasurementSyncFailure
import com.livesignalmap.mobile.domain.model.MeasurementSyncStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException

internal class MeasurementSynchronizer(
    private val dao: MeasurementSyncDao,
    private val sender: MeasurementSender,
    private val now: () -> Long = System::currentTimeMillis
) {
    suspend fun drain(): Long? {
        var localFailure: Exception? = null
        for (row in dao.getDue(now(), BATCH_SIZE)) {
            currentCoroutineContext().ensureActive()
            try {
                deliver(row)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Ошибка записи статуса не мешает обработать другие измерения из порции.
                localFailure = e
            }
        }
        localFailure?.let { throw it }
        return dao.getNextAttemptAt()
    }

    suspend fun requeue(id: String, failure: MeasurementSyncFailure): Boolean =
        failure.canRetryManually && dao.requeue(id, failure) == 1

    private suspend fun deliver(row: MeasurementEntity) {
        if (row.syncAttempts >= MAX_ATTEMPTS) {
            dao.finish(row.id, row.syncAttempts, MeasurementSyncStatus.FAILED, null,
                MeasurementSyncFailure.UNCONFIRMED, 0)
            return
        }

        val attempt = row.syncAttempts + 1
        val startedAt = now()
        val context = currentCoroutineContext()
        var reserved = false
        var dispatched = false
        try {
            // При гибели процесса резерв остаётся: после перезапуска неизвестно, начался ли POST.
            withContext(NonCancellable) {
                context.ensureActive()
                reserved = dao.claim(row.id, row.syncAttempts, startedAt, backoffAt(startedAt, attempt)) == 1
            }
            if (!reserved) return
            val result = try {
                sender.send(row) {
                    context.ensureActive()
                    dispatched = true
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                DeliveryResult.Rejected(MeasurementSyncFailure.UNCONFIRMED)
            }
            // Если результат уже получен, сохраняем его даже при отмене воркера.
            withContext(NonCancellable) {
                when (result) {
                    is DeliveryResult.Delivered ->
                        dao.finish(row.id, attempt, MeasurementSyncStatus.SYNCED, result.mappingStatus, null, 0)
                    is DeliveryResult.Rejected ->
                        dao.finish(row.id, attempt, MeasurementSyncStatus.FAILED, null, result.failure, 0)
                    is DeliveryResult.Retry -> {
                        val failedAt = now()
                        val nextAttempt = maxOf(
                            backoffAt(failedAt, attempt),
                            retryAfterAt(result.retryAfter, failedAt) ?: failedAt
                        )
                        // Даже после исчерпания попыток ручной повтор учитывает Retry-After.
                        val status = if (attempt < MAX_ATTEMPTS) MeasurementSyncStatus.PENDING else MeasurementSyncStatus.FAILED
                        dao.finish(row.id, attempt, status, null, result.failure, nextAttempt)
                    }
                }
            }
        } catch (e: CancellationException) {
            if (reserved) withContext(NonCancellable) {
                try {
                    if (!dispatched) {
                        dao.release(row.id, attempt, row.syncAttempts, row.nextSyncAttemptAt)
                    } else if (attempt == MAX_ATTEMPTS) {
                        dao.finish(row.id, attempt, MeasurementSyncStatus.FAILED, null,
                            MeasurementSyncFailure.UNCONFIRMED, 0)
                    }
                } catch (storageError: Exception) {
                    e.addSuppressed(storageError)
                }
            }
            throw e
        }
        context.ensureActive()
    }

    private fun backoffAt(now: Long, attempt: Int): Long =
        addDelay(now, BASE_DELAY_MS shl (attempt - 1))

    private fun retryAfterAt(header: String?, now: Long): Long? {
        val value = header?.trim()?.takeIf(String::isNotEmpty) ?: return null
        if (value.all { it in '0'..'9' }) {
            val seconds = value.toLongOrNull() ?: return Long.MAX_VALUE
            return if (seconds > Long.MAX_VALUE / 1000) Long.MAX_VALUE else addDelay(now, seconds * 1000)
        }
        return try {
            ZonedDateTime.parse(value, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli()
        } catch (_: DateTimeParseException) {
            null
        } catch (_: ArithmeticException) {
            null
        }
    }

    private fun addDelay(now: Long, delay: Long): Long =
        if (now > Long.MAX_VALUE - delay) Long.MAX_VALUE else now + delay

    internal companion object {
        const val BATCH_SIZE = 8
        const val MAX_ATTEMPTS = 5
        const val BASE_DELAY_MS = 30_000L
    }
}
