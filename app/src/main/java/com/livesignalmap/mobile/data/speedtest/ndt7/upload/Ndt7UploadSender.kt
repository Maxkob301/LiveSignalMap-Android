package com.livesignalmap.mobile.data.speedtest.ndt7.upload

import com.livesignalmap.mobile.data.speedtest.ndt7.MonotonicClock
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.yield
import okhttp3.WebSocket
import okio.ByteString.Companion.toByteString
import java.io.IOException
import kotlin.random.Random

internal class Ndt7UploadSender(
    private val clock: MonotonicClock = MonotonicClock.SYSTEM,
    private val durationMillis: Long = 10_000L,
    private val payloadSizeBytes: Int = 64 * 1024,
    private val maxQueueSizeBytes: Long = 1024L * 1024L,
    private val queuePollIntervalMillis: Long = 5L
) {

    init {
        require(durationMillis in 1L..13_000L) {
            "Invalid upload duration"
        }

        require(payloadSizeBytes in 1024..16 * 1024 * 1024) {
            "Invalid payload size"
        }

        require(
            maxQueueSizeBytes in
                    payloadSizeBytes.toLong()..16L * 1024L * 1024L
        ) {
            "Invalid maximum queue size"
        }

        require(queuePollIntervalMillis > 0) {
            "Queue poll interval must be positive"
        }
    }

    suspend fun send(webSocket: WebSocket) {
        val context = currentCoroutineContext()

        context.ensureActive()

        val payload = Random.nextBytes(
            payloadSizeBytes
        ).toByteString()

        val durationNanos = durationMillis * 1_000_000L
        val startedAtNanos = clock.nowNanos()

        while (
            clock.nowNanos() - startedAtNanos < durationNanos
        ) {
            context.ensureActive()

            if (
                webSocket.queueSize() >
                maxQueueSizeBytes - payload.size
            ) {
                delay(queuePollIntervalMillis)
                continue
            }

            if (!webSocket.send(payload)) {
                throw IOException(
                    "NDT7 upload message was rejected"
                )
            }

            yield()
        }
    }
}