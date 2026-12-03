package com.livesignalmap.mobile.domain.service

import com.livesignalmap.mobile.domain.model.NetworkState
import kotlinx.coroutines.flow.StateFlow

interface NetworkMonitor {

    val networkState: StateFlow<NetworkState>

    fun getCurrentState(): NetworkState
}