package com.livesignalmap.mobile.domain.model

data class NetworkState(
    val networkId: Long?,
    val transport: NetworkTransport,
    val hasInternetCapability: Boolean,
    val isValidated: Boolean,
    val isVpnActive: Boolean,
    val revision: Long = 0L
) {
    fun hasSameCharacteristics(other: NetworkState): Boolean {
        return copy(revision = 0L) ==
                other.copy(revision = 0L)
    }
    companion object {

        val DISCONNECTED = NetworkState(
            networkId = null,
            transport = NetworkTransport.NONE,
            hasInternetCapability = false,
            isValidated = false,
            isVpnActive = false
        )

        val UNKNOWN = NetworkState(
            networkId = null,
            transport = NetworkTransport.UNKNOWN,
            hasInternetCapability = false,
            isValidated = false,
            isVpnActive = false
        )
    }
}