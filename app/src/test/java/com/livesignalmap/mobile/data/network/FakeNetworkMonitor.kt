package com.livesignalmap.mobile.data.network

import com.livesignalmap.mobile.domain.model.NetworkState
import com.livesignalmap.mobile.domain.model.NetworkTransport
import com.livesignalmap.mobile.domain.service.NetworkMonitor
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class FakeNetworkMonitor(
    initialState: NetworkState = NetworkState(
        networkId = 101L,
        transport = NetworkTransport.WIFI,
        hasInternetCapability = true,
        isValidated = true,
        isVpnActive = false
    )
) : NetworkMonitor {

    private val _networkState =
        MutableStateFlow(initialState)

    override val networkState: StateFlow<NetworkState> =
        _networkState.asStateFlow()

    private var snapshotOverride: NetworkState? = null

    var onSnapshotRequested: (() -> Unit)? = null

    override fun getCurrentState(): NetworkState {
        val snapshot = (
                snapshotOverride ?: _networkState.value
                ).copy(revision = 0L)

        onSnapshotRequested?.invoke()

        return snapshot
    }

    fun updateState(newState: NetworkState) {
        val currentState = _networkState.value

        val normalizedState = newState.copy(
            revision = currentState.revision
        )

        if (normalizedState == currentState) return

        _networkState.value = normalizedState.copy(
            revision = currentState.revision + 1L
        )
    }

    fun setSnapshotOverride(state: NetworkState) {
        snapshotOverride = state
    }

    fun clearSnapshotOverride() {
        snapshotOverride = null
    }
}