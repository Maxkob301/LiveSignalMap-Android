package com.livesignalmap.mobile.domain.service

import com.livesignalmap.mobile.domain.exception.NetworkChangedException
import com.livesignalmap.mobile.domain.model.NetworkState
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

/**
 * Контролирует стабильность сетевого подключения
 * в процессе выполнения измерения скорости.
 */
class MeasurementNetworkGuard(
    private val networkMonitor: NetworkMonitor
) {

    fun captureInitialState(): NetworkState {
        return captureConsistentState()
    }

    suspend fun <T> executeWhileStable(
        initialState: NetworkState,
        operation: suspend () -> T
    ): T = coroutineScope {

        val observerJob = launch(
            start = CoroutineStart.UNDISPATCHED
        ) {
            networkMonitor.networkState.collect { currentState ->

                if (currentState != initialState) {
                    throw NetworkChangedException()
                }
            }
        }

        try {
            ensureActive()

            val result = operation()

            ensureActive()

            verifyFinalState(initialState)

            ensureActive()

            result

        } finally {
            observerJob.cancel()
        }
    }

    private fun verifyFinalState(initialState: NetworkState) {
        val finalState = captureConsistentState()

        if (finalState != initialState) {
            throw NetworkChangedException()
        }
    }

    private fun captureConsistentState(): NetworkState {
        val observedBefore =
            networkMonitor.networkState.value

        val snapshot =
            networkMonitor.getCurrentState()

        val observedAfter =
            networkMonitor.networkState.value

        if (observedBefore != observedAfter) {
            throw NetworkChangedException()
        }

        if (!snapshot.hasSameCharacteristics(observedAfter)) {
            throw NetworkChangedException()
        }

        return observedAfter
    }
}