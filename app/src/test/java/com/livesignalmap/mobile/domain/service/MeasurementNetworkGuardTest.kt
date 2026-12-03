package com.livesignalmap.mobile.domain.service

import com.livesignalmap.mobile.data.network.FakeNetworkMonitor
import com.livesignalmap.mobile.domain.exception.NetworkChangedException
import com.livesignalmap.mobile.domain.model.NetworkState
import com.livesignalmap.mobile.domain.model.NetworkTransport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.fail
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class MeasurementNetworkGuardTest {

    private lateinit var networkMonitor: FakeNetworkMonitor
    private lateinit var guard: MeasurementNetworkGuard

    @Before
    fun setUp() {
        networkMonitor = FakeNetworkMonitor()
        guard = MeasurementNetworkGuard(networkMonitor)
    }

    @Test
    fun capturesStableWifiState() {
        val expected = networkMonitor.networkState.value

        val actual = guard.captureInitialState()

        assertEquals(expected, actual)
    }

    @Test
    fun capturesStableCellularState() {
        networkMonitor.updateState(
            networkMonitor.networkState.value.copy(
                networkId = 102L,
                transport = NetworkTransport.CELLULAR
            )
        )

        val expected = networkMonitor.networkState.value

        val actual = guard.captureInitialState()

        assertEquals(expected, actual)
        assertEquals(NetworkTransport.CELLULAR, actual.transport)
    }

    @Test
    fun returnsObservedRevisionInsteadOfSnapshotRevision() {
        networkMonitor.updateState(
            networkMonitor.networkState.value.copy(
                networkId = 102L
            )
        )

        assertEquals(
            0L,
            networkMonitor.getCurrentState().revision
        )

        val actual = guard.captureInitialState()

        assertEquals(1L, actual.revision)
        assertEquals(networkMonitor.networkState.value, actual)
    }

    @Test
    fun rejectsSnapshotWithDifferentNetworkId() {
        networkMonitor.setSnapshotOverride(
            networkMonitor.networkState.value.copy(
                networkId = 102L
            )
        )

        assertThrows(NetworkChangedException::class.java) {
            guard.captureInitialState()
        }
    }

    @Test
    fun rejectsSnapshotWithDifferentVpnState() {
        networkMonitor.setSnapshotOverride(
            networkMonitor.networkState.value.copy(
                isVpnActive = true
            )
        )

        assertThrows(NetworkChangedException::class.java) {
            guard.captureInitialState()
        }
    }

    @Test
    fun rejectsDisconnectedSnapshotWithObservedWifi() {
        networkMonitor.setSnapshotOverride(
            NetworkState.DISCONNECTED
        )

        assertThrows(NetworkChangedException::class.java) {
            guard.captureInitialState()
        }
    }

    @Test
    fun rejectsNetworkChangeDuringSnapshotCapture() {
        networkMonitor.onSnapshotRequested = {
            networkMonitor.updateState(
                NetworkState.DISCONNECTED
            )
        }

        assertThrows(NetworkChangedException::class.java) {
            guard.captureInitialState()
        }
    }

    @Test
    fun rejectsTemporaryNetworkChangeDuringSnapshotCapture() {
        val initialState = networkMonitor.networkState.value

        networkMonitor.onSnapshotRequested = {
            networkMonitor.updateState(
                NetworkState.DISCONNECTED
            )

            networkMonitor.updateState(initialState)
        }

        assertThrows(NetworkChangedException::class.java) {
            guard.captureInitialState()
        }

        assertEquals(
            initialState.copy(
                revision = initialState.revision + 2L
            ),
            networkMonitor.networkState.value
        )
    }

    @Test
    fun allowsRepeatedPublicationOfUnchangedState() {
        val initialState = networkMonitor.networkState.value

        networkMonitor.onSnapshotRequested = {
            networkMonitor.updateState(initialState.copy())
        }

        val actual = guard.captureInitialState()

        assertEquals(initialState, actual)
        assertEquals(initialState, networkMonitor.networkState.value)
    }

    @Test
    fun capturesConsistentDisconnectedState() {
        networkMonitor.updateState(
            NetworkState.DISCONNECTED
        )

        val actual = guard.captureInitialState()

        assertEquals(networkMonitor.networkState.value, actual)
        assertEquals(NetworkTransport.NONE, actual.transport)
    }

    @Test
    fun capturesStateAfterSourcesBecomeConsistent() {
        networkMonitor.setSnapshotOverride(
            NetworkState.DISCONNECTED
        )

        assertThrows(NetworkChangedException::class.java) {
            guard.captureInitialState()
        }

        networkMonitor.clearSnapshotOverride()

        val actual = guard.captureInitialState()

        assertEquals(networkMonitor.networkState.value, actual)
    }

    @Test
    fun allowsRepeatedPublicationDuringOperation() = runTest {
        val initialState = guard.captureInitialState()

        val result = guard.executeWhileStable(initialState) {
            networkMonitor.updateState(initialState.copy())

            delay(1_000L)

            42
        }

        assertEquals(42, result)
        assertEquals(
            initialState,
            networkMonitor.networkState.value
        )
    }

    @Test
    fun returnsOperationResultWhenNetworkIsStable() = runTest {
        val initialState = guard.captureInitialState()

        val result = guard.executeWhileStable(initialState) {
            delay(1_000L)
            42
        }

        assertEquals(42, result)
    }

    @Test
    fun cancelsOperationWhenNetworkTransportChanges() = runTest {
        supervisorScope {
            val initialState = guard.captureInitialState()

            var operationStarted = false
            var operationCompleted = false
            var operationFinallyExecuted = false

            val task = async {
                guard.executeWhileStable(initialState) {
                    operationStarted = true

                    try {
                        delay(10_000L)

                        operationCompleted = true

                        42
                    } finally {
                        operationFinallyExecuted = true
                    }
                }
            }

            runCurrent()

            assertTrue(operationStarted)

            networkMonitor.updateState(
                initialState.copy(
                    networkId = 102L,
                    transport = NetworkTransport.CELLULAR
                )
            )

            runCurrent()

            assertSuspendThrows<NetworkChangedException> {
                task.await()
            }

            assertFalse(operationCompleted)
            assertTrue(operationFinallyExecuted)
            assertTrue(task.isCompleted)
        }
    }

    @Test
    fun cancelsOperationWhenVpnBecomesActive() = runTest {
        supervisorScope {
            val initialState = guard.captureInitialState()

            val task = async {
                guard.executeWhileStable(initialState) {
                    delay(10_000L)
                    42
                }
            }

            runCurrent()

            networkMonitor.updateState(
                initialState.copy(
                    isVpnActive = true
                )
            )

            runCurrent()

            assertSuspendThrows<NetworkChangedException> {
                task.await()
            }

            assertTrue(task.isCompleted)
        }
    }

    @Test
    fun cancelsOperationWhenNetworkDisconnects() = runTest {
        supervisorScope {
            val initialState = guard.captureInitialState()

            val task = async {
                guard.executeWhileStable(initialState) {
                    delay(10_000L)
                    42
                }
            }

            runCurrent()

            networkMonitor.updateState(
                NetworkState.DISCONNECTED
            )

            runCurrent()

            assertSuspendThrows<NetworkChangedException> {
                task.await()
            }

            assertTrue(task.isCompleted)
        }
    }

    @Test
    fun rejectsTemporaryNetworkChangeDuringOperation() = runTest {
        supervisorScope {
            val initialState = guard.captureInitialState()

            val task = async {
                guard.executeWhileStable(initialState) {
                    delay(10_000L)
                    42
                }
            }

            runCurrent()

            networkMonitor.updateState(
                NetworkState.DISCONNECTED
            )

            networkMonitor.updateState(initialState)

            runCurrent()

            assertSuspendThrows<NetworkChangedException> {
                task.await()
            }

            assertEquals(
                initialState.revision + 2L,
                networkMonitor.networkState.value.revision
            )

            assertTrue(
                initialState.hasSameCharacteristics(
                    networkMonitor.networkState.value
                )
            )
        }
    }

    @Test
    fun doesNotStartOperationWhenInitialStateIsOutdated() = runTest {
        val initialState = guard.captureInitialState()

        networkMonitor.updateState(
            NetworkState.DISCONNECTED
        )

        var operationStarted = false

        assertSuspendThrows<NetworkChangedException> {
            guard.executeWhileStable(initialState) {
                operationStarted = true
                42
            }
        }

        assertFalse(operationStarted)
    }

    @Test
    fun rejectsResultWhenFinalSnapshotIsInconsistent() = runTest {
        val initialState = guard.captureInitialState()

        var operationCompleted = false

        assertSuspendThrows<NetworkChangedException> {
            guard.executeWhileStable(initialState) {
                networkMonitor.setSnapshotOverride(
                    NetworkState.DISCONNECTED
                )

                operationCompleted = true

                42
            }
        }

        assertTrue(operationCompleted)

        assertEquals(
            initialState,
            networkMonitor.networkState.value
        )
    }

    @Test
    fun rejectsNetworkChangeDuringFinalSnapshotCapture() = runTest {
        val initialState = guard.captureInitialState()

        assertSuspendThrows<NetworkChangedException> {
            guard.executeWhileStable(initialState) {

                networkMonitor.onSnapshotRequested = {
                    networkMonitor.updateState(
                        NetworkState.DISCONNECTED
                    )
                }

                42
            }
        }

        assertEquals(
            NetworkTransport.NONE,
            networkMonitor.networkState.value.transport
        )
    }

    @Test
    fun rejectsResultBeforeObserverProcessesNetworkChange() = runTest {
        val initialState = guard.captureInitialState()

        assertSuspendThrows<NetworkChangedException> {
            guard.executeWhileStable(initialState) {
                networkMonitor.updateState(
                    initialState.copy(
                        networkId = 102L
                    )
                )

                42
            }
        }

        assertEquals(
            102L,
            networkMonitor.networkState.value.networkId
        )
    }

    @Test
    fun propagatesOriginalOperationException() = runTest {
        val initialState = guard.captureInitialState()

        val expectedException = IOException(
            "Measurement failed"
        )

        val actualException =
            assertSuspendThrows<IOException> {
                guard.executeWhileStable(initialState) {
                    delay(1_000L)

                    throw expectedException
                }
            }

        assertEquals(
            expectedException.javaClass,
            actualException.javaClass
        )

        assertEquals(
            expectedException.message,
            actualException.message
        )
    }

    @Test
    fun propagatesExternalCancellation() = runTest {
        val initialState = guard.captureInitialState()

        var operationFinallyExecuted = false

        val task = async {
            guard.executeWhileStable(initialState) {
                try {
                    delay(10_000L)
                    42
                } finally {
                    operationFinallyExecuted = true
                }
            }
        }

        runCurrent()

        advanceTimeBy(1_000L)

        task.cancelAndJoin()

        assertSuspendThrows<CancellationException> {
            task.await()
        }

        assertTrue(task.isCancelled)
        assertTrue(task.isCompleted)
        assertTrue(operationFinallyExecuted)
    }

    @Test
    fun canExecuteAgainAfterNetworkChange() = runTest {
        val initialState = guard.captureInitialState()

        assertSuspendThrows<NetworkChangedException> {
            guard.executeWhileStable(initialState) {
                networkMonitor.updateState(
                    NetworkState.DISCONNECTED
                )

                42
            }
        }

        networkMonitor.updateState(initialState)

        val newInitialState = guard.captureInitialState()

        val result = guard.executeWhileStable(newInitialState) {
            delay(1_000L)
            100
        }

        assertEquals(100, result)

        assertEquals(
            initialState.revision + 2L,
            newInitialState.revision
        )
    }

    private suspend inline fun <reified T : Throwable>
            assertSuspendThrows(
        crossinline operation: suspend () -> Unit
    ): T {

        try {
            operation()
        } catch (e: Throwable) {
            if (e is T) {
                return e
            }

            throw e
        }

        throw AssertionError(
            "Expected exception: ${T::class.java.simpleName}"
        )
    }
}