package com.livesignalmap.mobile.data.speedtest.ndt7.upload

import com.livesignalmap.mobile.data.speedtest.ndt7.MonotonicClock
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import okhttp3.Request
import okhttp3.WebSocket
import okio.ByteString
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class Ndt7UploadSenderTest {

    @Test
    fun sendsBinaryMessages() = runTest {
        val clock = TestMonotonicClock()
        val socket = FakeWebSocket()

        socket.onSend = {
            socket.queuedBytes = 0L
            clock.advanceMillis(10)
        }

        createSender(clock).send(socket)

        assertTrue(socket.messages.isNotEmpty())
        assertEquals(0, socket.textMessagesCount)
    }

    @Test
    fun respectsConfiguredPayloadSize() = runTest {
        val clock = TestMonotonicClock()
        val socket = FakeWebSocket()

        socket.onSend = {
            socket.queuedBytes = 0L
            clock.advanceMillis(10)
        }

        createSender(clock).send(socket)

        assertTrue(socket.messages.isNotEmpty())

        assertTrue(
            socket.messages.all {
                it.size == PAYLOAD_SIZE
            }
        )
    }

    @Test
    fun reusesGeneratedPayload() = runTest {
        val clock = TestMonotonicClock()
        val socket = FakeWebSocket()

        socket.onSend = {
            socket.queuedBytes = 0L
            clock.advanceMillis(10)
        }

        createSender(clock).send(socket)

        assertTrue(socket.messages.size > 1)

        val firstPayload = socket.messages.first()

        socket.messages.forEach {
            assertSame(firstPayload, it)
        }
    }

    @Test
    fun stopsAfterConfiguredDuration() = runTest {
        val clock = TestMonotonicClock()
        val socket = FakeWebSocket()

        socket.onSend = {
            socket.queuedBytes = 0L
            clock.advanceMillis(10)
        }

        createSender(clock).send(socket)

        assertEquals(10, socket.messages.size)
        assertEquals(100_000_000L, clock.nowNanos())
    }

    @Test
    fun fullQueuePreventsSending() = runTest {
        val clock = MonotonicClock {
            testScheduler.currentTime * 1_000_000L
        }

        val socket = FakeWebSocket(
            initialQueueSize = MAX_QUEUE_SIZE
        )

        createSender(clock).send(socket)

        assertTrue(socket.messages.isEmpty())
        assertEquals(100L, testScheduler.currentTime)
    }

    @Test
    fun sendingResumesWhenQueueHasSpace() = runTest {
        val clock = MonotonicClock {
            testScheduler.currentTime * 1_000_000L
        }

        val socket = FakeWebSocket(
            initialQueueSize = MAX_QUEUE_SIZE
        )

        val sender = createSender(clock)

        val job = launch {
            sender.send(socket)
        }

        try {
            runCurrent()

            assertTrue(socket.messages.isEmpty())

            socket.queuedBytes =
                MAX_QUEUE_SIZE - PAYLOAD_SIZE

            testScheduler.advanceTimeBy(5L)
            runCurrent()

            assertEquals(1, socket.messages.size)
            assertEquals(MAX_QUEUE_SIZE, socket.queuedBytes)
        } finally {
            job.cancelAndJoin()
        }
    }

    @Test
    fun queueNeverExceedsConfiguredLimit() = runTest {
        val clock = MonotonicClock {
            testScheduler.currentTime * 1_000_000L
        }

        val socket = FakeWebSocket()

        createSender(clock).send(socket)

        assertEquals(4, socket.messages.size)

        assertEquals(
            MAX_QUEUE_SIZE,
            socket.maximumObservedQueueSize
        )
    }

    @Test
    fun rejectedMessageThrowsIOException() = runTest {
        val clock = TestMonotonicClock()
        val socket = FakeWebSocket()

        socket.acceptMessages = false

        val exception = try {
            createSender(clock).send(socket)
            fail("Expected IOException")
            null
        } catch (e: IOException) {
            e
        }

        assertEquals(
            "NDT7 upload message was rejected",
            exception?.message
        )

        assertEquals(1, socket.sendAttempts)
        assertTrue(socket.messages.isEmpty())
    }

    @Test
    fun cancellationDuringSendingStopsSender() = runTest {
        val clock = TestMonotonicClock()
        val socket = FakeWebSocket()

        val job = launch {
            createSender(clock).send(socket)
        }

        socket.onSend = {
            job.cancel()
        }

        job.join()

        assertTrue(job.isCancelled)
        assertEquals(1, socket.messages.size)
    }

    @Test
    fun cancellationWhileWaitingForQueueStopsSender() =
        runTest {
            val clock = MonotonicClock {
                testScheduler.currentTime * 1_000_000L
            }

            val socket = FakeWebSocket(
                initialQueueSize = MAX_QUEUE_SIZE
            )

            val job = launch {
                createSender(clock).send(socket)
            }

            runCurrent()

            assertTrue(job.isActive)
            assertTrue(socket.messages.isEmpty())

            job.cancelAndJoin()

            assertTrue(job.isCancelled)
            assertTrue(socket.messages.isEmpty())
        }

    @Test
    fun senderDoesNotCloseWebSocket() = runTest {
        val clock = TestMonotonicClock()
        val socket = FakeWebSocket()

        socket.onSend = {
            socket.queuedBytes = 0L
            clock.advanceMillis(10)
        }

        createSender(clock).send(socket)

        assertEquals(0, socket.closeCalls)
        assertEquals(0, socket.cancelCalls)
    }

    @Test
    fun invalidDurationIsRejected() {
        listOf(-1L, 0L, 13_001L).forEach { duration ->
            assertThrows(
                IllegalArgumentException::class.java
            ) {
                Ndt7UploadSender(
                    durationMillis = duration
                )
            }
        }
    }

    @Test
    fun invalidPayloadSizeIsRejected() {
        listOf(
            -1,
            0,
            1023,
            16 * 1024 * 1024 + 1
        ).forEach { size ->
            assertThrows(
                IllegalArgumentException::class.java
            ) {
                Ndt7UploadSender(
                    payloadSizeBytes = size
                )
            }
        }
    }

    @Test
    fun invalidQueueSizeIsRejected() {
        listOf(
            0L,
            1023L,
            16L * 1024L * 1024L + 1L
        ).forEach { size ->
            assertThrows(
                IllegalArgumentException::class.java
            ) {
                Ndt7UploadSender(
                    payloadSizeBytes = 1024,
                    maxQueueSizeBytes = size
                )
            }
        }
    }

    @Test
    fun invalidQueuePollIntervalIsRejected() {
        listOf(-1L, 0L).forEach { interval ->
            assertThrows(
                IllegalArgumentException::class.java
            ) {
                Ndt7UploadSender(
                    queuePollIntervalMillis = interval
                )
            }
        }
    }

    private fun createSender(
        clock: MonotonicClock
    ): Ndt7UploadSender {
        return Ndt7UploadSender(
            clock = clock,
            durationMillis = 100L,
            payloadSizeBytes = PAYLOAD_SIZE,
            maxQueueSizeBytes = MAX_QUEUE_SIZE,
            queuePollIntervalMillis = 5L
        )
    }

    private class TestMonotonicClock : MonotonicClock {

        private var nanos = 0L

        override fun nowNanos(): Long = nanos

        fun advanceMillis(millis: Long) {
            nanos += millis * 1_000_000L
        }
    }

    private class FakeWebSocket(
        initialQueueSize: Long = 0L
    ) : WebSocket {

        val messages = mutableListOf<ByteString>()

        var queuedBytes = initialQueueSize
        var maximumObservedQueueSize = initialQueueSize

        var acceptMessages = true
        var sendAttempts = 0
        var textMessagesCount = 0
        var closeCalls = 0
        var cancelCalls = 0

        var onSend: (() -> Unit)? = null

        override fun request(): Request {
            return Request.Builder()
                .url("https://example.com")
                .build()
        }

        override fun queueSize(): Long {
            return queuedBytes
        }

        override fun send(bytes: ByteString): Boolean {
            sendAttempts++

            if (!acceptMessages) return false

            messages.add(bytes)

            queuedBytes += bytes.size.toLong()

            maximumObservedQueueSize = maxOf(
                maximumObservedQueueSize,
                queuedBytes
            )

            onSend?.invoke()

            return true
        }

        override fun send(text: String): Boolean {
            textMessagesCount++
            return acceptMessages
        }

        override fun close(
            code: Int,
            reason: String?
        ): Boolean {
            closeCalls++
            return true
        }

        override fun cancel() {
            cancelCalls++
        }
    }

    private companion object {
        const val PAYLOAD_SIZE = 1024
        const val MAX_QUEUE_SIZE = 4096L
    }
}