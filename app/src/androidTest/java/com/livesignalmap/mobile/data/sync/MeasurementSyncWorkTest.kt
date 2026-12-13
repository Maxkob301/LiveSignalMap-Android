package com.livesignalmap.mobile.data.sync

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.work.Configuration
import androidx.work.CoroutineWorker
import androidx.work.ListenableWorker
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import androidx.work.await
import androidx.work.testing.WorkManagerTestInitHelper
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MeasurementSyncWorkTest {
    @Test
    fun signalFromNewMeasurementWhileWorkerIsFinishingRunsInTheSameUniqueQueue() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val started = Channel<CompletableDeferred<Unit>>(Channel.UNLIMITED)
        val config = Configuration.Builder().setWorkerFactory(object : WorkerFactory() {
            override fun createWorker(
                appContext: Context,
                workerClassName: String,
                workerParameters: WorkerParameters
            ): ListenableWorker? {
                if (workerClassName != MeasurementSyncWorker::class.java.name) return null
                return object : CoroutineWorker(appContext, workerParameters) {
                    override suspend fun doWork(): Result {
                        val finish = CompletableDeferred<Unit>()
                        started.send(finish)
                        finish.await()
                        return Result.success()
                    }
                }
            }
        }).build()
        WorkManagerTestInitHelper.initializeTestWorkManager(context, config)
        val manager = WorkManager.getInstance(context)
        val driver = requireNotNull(WorkManagerTestInitHelper.getTestDriver(context))
        val quota = MeasurementServerQuota()
        var now = 1_000L
        val scheduler = MeasurementSyncWork(manager, quota) { now }

        try {
            withTimeout(10_000) {
                scheduler.enqueue().await()
                val first = manager.getWorkInfosForUniqueWorkFlow(MeasurementSyncWork.QUEUE)
                    .first { it.size == 1 }.single()
                driver.setAllConstraintsMet(first.id)
                val finishFirst = started.receive()

                // Первый воркер уже прочитал очередь, а новое измерение только что сохранено.
                scheduler.enqueue().await()
                val second = manager.getWorkInfosForUniqueWorkFlow(MeasurementSyncWork.QUEUE)
                    .first { it.size == 2 }.single { it.id != first.id }
                assertEquals(WorkInfo.State.BLOCKED, second.state)
                driver.setAllConstraintsMet(second.id)
                finishFirst.complete(Unit)

                val finishSecond = started.receive()
                finishSecond.complete(Unit)
                manager.getWorkInfoByIdFlow(second.id).filterNotNull()
                    .first { it.state == WorkInfo.State.SUCCEEDED }

                quota.record("86400", now, MeasurementServerQuota.Refund("row", 1, 0))
                quota.finishRefund()
                repeat(3) { scheduler.enqueue().await() }
                val quotaWake = manager.getWorkInfosForUniqueWork(MeasurementSyncWork.QUOTA_WAKE).get().single()
                assertEquals(WorkInfo.State.ENQUEUED, quotaWake.state)
                assertTrue(started.tryReceive().isFailure)
                assertEquals(2, manager.getWorkInfosForUniqueWork(MeasurementSyncWork.QUEUE).get().size)

                now += 86_400_000
                scheduler.enqueue().await()
                val resumed = manager.getWorkInfosForUniqueWork(MeasurementSyncWork.QUEUE).get()
                    .single { it.id != first.id && it.id != second.id }
                driver.setAllConstraintsMet(resumed.id)
                started.receive().complete(Unit)
                manager.getWorkInfoByIdFlow(resumed.id).filterNotNull()
                    .first { it.state == WorkInfo.State.SUCCEEDED }
            }
        } finally {
            manager.cancelUniqueWork(MeasurementSyncWork.QUEUE).await()
            manager.cancelUniqueWork(MeasurementSyncWork.QUOTA_WAKE).await()
        }
        Unit
    }
}
