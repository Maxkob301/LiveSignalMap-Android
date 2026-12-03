package com.livesignalmap.mobile.data.speedtest.ndt7.upload

import com.livesignalmap.mobile.data.speedtest.ndt7.model.Ndt7UploadResult
import java.io.IOException
import java.net.ProtocolException
import org.junit.Assert.*
import org.junit.Test

class Ndt7UploadCompletionTest {
    private val measurement = Ndt7UploadResult(
        uploadMbps = 1.6,
        latencyMs = null,
        receivedBytes = 2_000_000L,
        elapsedTimeMicros = 10_000_000L
    )

    @Test
    fun normalCloseCompletesWithEitherCallbackOrder() {
        for (closedFirst in listOf(false, true)) {
            val completion = Ndt7UploadClient.Completion()

            if (closedFirst) completion.onClosed(1000)
            else completion.onClosing(1000) { measurement }

            assertFalse(completion.isFinished())

            if (closedFirst) completion.onClosing(1000) { measurement }
            else completion.onClosed(1000)

            assertEquals(measurement, completion.result())
            assertFalse(completion.wasRecovered())
        }
    }

    @Test
    fun deadlineAndTransportErrorRecoverWithEitherEventOrder() {
        for (failureFirst in listOf(false, true)) {
            val completion = Ndt7UploadClient.Completion()
            completion.onClosing(1000) { measurement }

            if (failureFirst) {
                completion.onFailure(IOException("Connection reset"), recoverable = true)
                completion.deadlineReached()
            } else {
                completion.deadlineReached()
                completion.onFailure(IOException("Connection reset"), recoverable = true)
            }
            completion.onClosed(1000)

            assertEquals(measurement, completion.result())
            assertTrue(completion.wasRecovered())
        }
    }

    @Test
    fun deadlineAndTransportErrorNeverRecoverWithoutPeerEvidence() {
        for (failureFirst in listOf(false, true)) {
            val completion = Ndt7UploadClient.Completion()
            completion.onClosed(1000)
            val failure = IOException("Connection reset")

            if (failureFirst) {
                completion.onFailure(failure, recoverable = true)
                completion.deadlineReached()
                assertSame(failure, assertThrows(IOException::class.java) { completion.result() })
            } else {
                completion.deadlineReached()
                completion.onFailure(failure, recoverable = true)
                val error = assertThrows(IOException::class.java) { completion.result() }
                assertEquals("NDT7 upload measurement timed out", error.message)
            }
            completion.onClosing(1000) { measurement }

            assertThrows(IOException::class.java) { completion.result() }
            assertFalse(completion.wasRecovered())
        }
    }

    @Test
    fun nonRecoverableFailureAfterPeerCloseIsNotOverwrittenByDeadline() {
        val completion = Ndt7UploadClient.Completion()
        val failure = ProtocolException("Invalid WebSocket frame")
        completion.onClosing(1000) { measurement }
        completion.onFailure(failure, recoverable = false)
        completion.deadlineReached()

        assertSame(failure, assertThrows(IOException::class.java) { completion.result() })
        assertFalse(completion.wasRecovered())
    }
}
