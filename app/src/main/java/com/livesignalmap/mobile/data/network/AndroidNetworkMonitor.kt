package com.livesignalmap.mobile.data.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import com.livesignalmap.mobile.domain.model.NetworkState
import com.livesignalmap.mobile.domain.model.NetworkTransport
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import com.livesignalmap.mobile.domain.service.NetworkMonitor

class AndroidNetworkMonitor(context: Context) : NetworkMonitor, AutoCloseable {

    private val connectivityManager: ConnectivityManager =
        checkNotNull(
            context.applicationContext.getSystemService(
                ConnectivityManager::class.java
            )
        ) {
            "ConnectivityManager is unavailable"
        }

    private val stateLock = Any()

    private var callbackReceived = false

    private var isClosed = false
    private val _networkState =
        MutableStateFlow(NetworkState.UNKNOWN)

    override val networkState: StateFlow<NetworkState> =
        _networkState.asStateFlow()

    private val networkCallback =
        object : ConnectivityManager.NetworkCallback() {

            private var currentNetwork: Network? = null

            override fun onAvailable(network: Network) {
                synchronized(stateLock) {
                    if (isClosed) return

                    callbackReceived = true
                    currentNetwork = network

                    publishState(
                        toNetworkState(network, null)
                    )
                }
            }

            override fun onCapabilitiesChanged(
                network: Network,
                networkCapabilities: NetworkCapabilities
            ) {
                synchronized(stateLock) {
                    if (isClosed) return
                    if (network != currentNetwork) return

                    callbackReceived = true

                    publishState(
                        toNetworkState(
                            network,
                            networkCapabilities
                        )
                    )
                }
            }

            override fun onLost(network: Network) {
                synchronized(stateLock) {
                    if (isClosed) return
                    if (network != currentNetwork) return

                    callbackReceived = true
                    currentNetwork = null

                    publishState(NetworkState.DISCONNECTED)
                }
            }
        }

    init {
        connectivityManager.registerDefaultNetworkCallback(
            networkCallback
        )

        try {
            val initialState = getCurrentState()

            synchronized(stateLock) {
                if (!callbackReceived) {
                    publishState(initialState)
                }
            }
        } catch (e: Exception) {
            try {
                close()
            } catch (closeException: Exception) {
                e.addSuppressed(closeException)
            }

            throw e
        }
    }
    override fun close() {
        synchronized(stateLock) {
            if (isClosed) return

            isClosed = true

            publishState(NetworkState.UNKNOWN)
        }

        connectivityManager.unregisterNetworkCallback(
            networkCallback
        )
    }

    override fun getCurrentState(): NetworkState {
        val network = connectivityManager.activeNetwork
            ?: return NetworkState.DISCONNECTED

        val capabilities =
            connectivityManager.getNetworkCapabilities(network)

        return toNetworkState(network, capabilities)
    }

    /**
     * Публикует новое состояние сети и увеличивает его версию (revision),
     * если изменились отслеживаемые характеристики подключения.
     *
     * Если характеристики сети остались прежними, состояние не обновляется.
     *
     * Метод должен вызываться только внутри блока synchronized(stateLock)
     * для обеспечения потокобезопасности сравнения и обновления состояния.
     */
    private fun publishState(newState: NetworkState) {
        val currentState = _networkState.value

        val normalizedState = newState.copy(
            revision = currentState.revision
        )

        if (normalizedState == currentState) return

        _networkState.value = normalizedState.copy(
            revision = currentState.revision + 1L
        )
    }

    private fun toNetworkState(
        network: Network,
        capabilities: NetworkCapabilities?
    ): NetworkState {

        if (capabilities == null) {
            return NetworkState(
                networkId = network.networkHandle,
                transport = NetworkTransport.UNKNOWN,
                hasInternetCapability = false,
                isValidated = false,
                isVpnActive = false
            )
        }

        return NetworkState(
            networkId = network.networkHandle,
            transport = resolveTransport(capabilities),
            hasInternetCapability = capabilities.hasCapability(
                NetworkCapabilities.NET_CAPABILITY_INTERNET
            ),
            isValidated = capabilities.hasCapability(
                NetworkCapabilities.NET_CAPABILITY_VALIDATED
            ),
            isVpnActive = capabilities.hasTransport(
                NetworkCapabilities.TRANSPORT_VPN
            )
        )
    }

    private fun resolveTransport(
        capabilities: NetworkCapabilities
    ): NetworkTransport {
        return when {
            capabilities.hasTransport(
                NetworkCapabilities.TRANSPORT_WIFI
            ) -> NetworkTransport.WIFI

            capabilities.hasTransport(
                NetworkCapabilities.TRANSPORT_CELLULAR
            ) -> NetworkTransport.CELLULAR

            capabilities.hasTransport(
                NetworkCapabilities.TRANSPORT_ETHERNET
            ) -> NetworkTransport.ETHERNET

            else -> NetworkTransport.OTHER
        }
    }
}