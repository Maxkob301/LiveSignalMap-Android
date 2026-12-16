package com.livesignalmap.mobile.data.sync

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.Operation
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.await
import com.livesignalmap.mobile.LiveSignalMapApplication
import kotlinx.coroutines.CancellationException
import java.util.concurrent.TimeUnit
import java.util.logging.Logger

internal class MeasurementSyncWork(
    private val workManager: WorkManager,
    private val quota: MeasurementServerQuota = MeasurementServerQuota(),
    private val now: () -> Long = System::currentTimeMillis
) {
    fun enqueue(replaceQuotaWake: Boolean = false): Operation {
        val time = now()
        // If storage is unavailable, the worker applies the same gate before touching the queue.
        val resumeAt = runCatching { quota.resumeAt(time) }.getOrNull()
        return if (resumeAt == null) enqueueDrain() else scheduleWake(
            QUOTA_WAKE, resumeAt, time,
            if (replaceQuotaWake) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP
        )
    }

    private fun enqueueDrain(): Operation = workManager.enqueueUniqueWork(
        QUEUE,
        // KEEP потерял бы сигнал от вставки после последнего чтения работающего воркера.
        ExistingWorkPolicy.APPEND_OR_REPLACE,
        OneTimeWorkRequestBuilder<MeasurementSyncWorker>()
            .setConstraints(CONNECTED)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()
    )

    fun wakeAt(nextAttempt: Long, now: Long): Operation {
        val resumeAt = quota.resumeAt(now)
        if (resumeAt != null) return scheduleWake(QUOTA_WAKE, resumeAt, now, ExistingWorkPolicy.KEEP)
        return scheduleWake(WAKE, nextAttempt, now, ExistingWorkPolicy.REPLACE)
    }

    private fun scheduleWake(name: String, nextAttempt: Long, now: Long, policy: ExistingWorkPolicy): Operation {
        // Отложенный сигнал не занимает очередь: новые измерения можно посылать сразу.
        val maxDelay = TimeUnit.DAYS.toMillis(1)
        val latestWake = if (now > Long.MAX_VALUE - maxDelay) Long.MAX_VALUE else now + maxDelay
        val delayMillis = nextAttempt.coerceIn(now, latestWake) - now
        return workManager.enqueueUniqueWork(
            name,
            policy,
            OneTimeWorkRequestBuilder<MeasurementSyncWakeWorker>()
                .addTag(name)
                .setConstraints(CONNECTED)
                .setInitialDelay(delayMillis, TimeUnit.MILLISECONDS)
                .build()
        )
    }

    fun installRecovery(): Operation = workManager.enqueueUniquePeriodicWork(
        RECOVERY,
        ExistingPeriodicWorkPolicy.KEEP,
        PeriodicWorkRequestBuilder<MeasurementSyncWakeWorker>(15, TimeUnit.MINUTES)
            .setConstraints(CONNECTED)
            .build()
    )

    internal companion object {
        const val QUEUE = "measurement-sync"
        const val WAKE = "measurement-sync-wake"
        const val QUOTA_WAKE = "measurement-sync-quota-wake"
        const val RECOVERY = "measurement-sync-recovery"
        val CONNECTED: Constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()
    }
}

// Имена классов используются WorkManager при восстановлении работы из его базы данных.
class MeasurementSyncWorker(context: Context, parameters: WorkerParameters) :
    CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        val app = applicationContext as LiveSignalMapApplication
        if (!app.canSyncMeasurements()) return Result.success()
        return try {
            val nextAttempt = app.measurementSynchronizer.drain()
            if (nextAttempt != null) {
                val now = System.currentTimeMillis()
                if (nextAttempt <= now) app.measurementSyncWork.enqueue().await()
                else app.measurementSyncWork.wakeAt(nextAttempt, now).await()
            }
            Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            LOGGER.warning("Не удалось обработать очередь измерений: ${e.javaClass.simpleName}")
            // После нескольких сбоев освобождаем цепочку. Очередь остаётся в Room.
            if (runAttemptCount < 3) Result.retry() else Result.success()
        }
    }

    private companion object {
        val LOGGER: Logger = Logger.getLogger(MeasurementSyncWorker::class.java.name)
    }
}

class MeasurementSyncWakeWorker(context: Context, parameters: WorkerParameters) :
    CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        val app = applicationContext as LiveSignalMapApplication
        if (!app.canSyncMeasurements()) return Result.success()
        return try {
            app.measurementSyncWork.enqueue(replaceQuotaWake = MeasurementSyncWork.QUOTA_WAKE in tags).await()
            Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            if (runAttemptCount < 3) Result.retry() else Result.success()
        }
    }
}
