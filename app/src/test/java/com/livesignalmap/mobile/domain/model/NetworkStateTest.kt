package com.livesignalmap.mobile.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse


class NetworkStateTest {

    @Test
    fun disconnectedStateHasExpectedProperties() {
        val state = NetworkState.DISCONNECTED

        assertNull(state.networkId)
        assertEquals(NetworkTransport.NONE, state.transport)
        assertFalse(state.hasInternetCapability)
        assertFalse(state.isValidated)
        assertFalse(state.isVpnActive)
        assertEquals(0L, state.revision)
    }

    @Test
    fun unknownStateHasExpectedProperties() {
        val state = NetworkState.UNKNOWN

        assertNull(state.networkId)
        assertEquals(NetworkTransport.UNKNOWN, state.transport)
        assertFalse(state.hasInternetCapability)
        assertFalse(state.isValidated)
        assertFalse(state.isVpnActive)
        assertEquals(0L, state.revision)
    }

    @Test
    fun unknownAndDisconnectedStatesAreDifferent() {
        assertNotEquals(
            NetworkState.UNKNOWN,
            NetworkState.DISCONNECTED
        )
    }

    @Test
    fun statesWithDifferentRevisionsAreNotEqual() {
        val initialState = createWifiState()

        val updatedState = initialState.copy(
            revision = 1L
        )

        assertNotEquals(initialState, updatedState)
    }

    @Test
    fun copyingRevisionPreservesNetworkProperties() {
        val initialState = createWifiState()

        val updatedState = initialState.copy(
            revision = 10L
        )

        assertEquals(10L, updatedState.revision)

        assertEquals(
            initialState,
            updatedState.copy(
                revision = initialState.revision
            )
        )
    }

    @Test
    fun sameCharacteristicsReturnsTrueForIdenticalStates() {
        val first = createReferenceNetworkState()
        val second = first.copy()

        assertTrue(
            first.hasSameCharacteristics(second)
        )
    }

    @Test
    fun sameCharacteristicsIgnoresRevision() {
        val first = createReferenceNetworkState()

        val second = first.copy(
            revision = 100L
        )

        assertFalse(first == second)

        assertTrue(
            first.hasSameCharacteristics(second)
        )

        assertTrue(
            second.hasSameCharacteristics(first)
        )
    }

    @Test
    fun sameCharacteristicsDetectsNetworkIdChange() {
        val first = createReferenceNetworkState()

        val second = first.copy(
            networkId = 102L
        )

        assertFalse(
            first.hasSameCharacteristics(second)
        )
    }

    @Test
    fun sameCharacteristicsDetectsTransportChange() {
        val first = createReferenceNetworkState()

        val second = first.copy(
            transport = NetworkTransport.CELLULAR
        )

        assertFalse(
            first.hasSameCharacteristics(second)
        )
    }

    @Test
    fun sameCharacteristicsDetectsInternetCapabilityChange() {
        val first = createReferenceNetworkState()

        val second = first.copy(
            hasInternetCapability = false
        )

        assertFalse(
            first.hasSameCharacteristics(second)
        )
    }

    @Test
    fun sameCharacteristicsDetectsValidationChange() {
        val first = createReferenceNetworkState()

        val second = first.copy(
            isValidated = false
        )

        assertFalse(
            first.hasSameCharacteristics(second)
        )
    }

    @Test
    fun sameCharacteristicsDetectsVpnChange() {
        val first = createReferenceNetworkState()

        val second = first.copy(
            isVpnActive = true
        )

        assertFalse(
            first.hasSameCharacteristics(second)
        )
    }

    @Test
    fun sameCharacteristicsDetectsDisconnection() {
        val first = createReferenceNetworkState()

        assertFalse(
            first.hasSameCharacteristics(
                NetworkState.DISCONNECTED
            )
        )
    }

    @Test
    fun sameCharacteristicsDetectsUnknownNetworkState() {
        val first = createReferenceNetworkState()

        assertFalse(
            first.hasSameCharacteristics(
                NetworkState.UNKNOWN
            )
        )
    }

    private fun createWifiState(): NetworkState {
        return NetworkState(
            networkId = 101L,
            transport = NetworkTransport.WIFI,
            hasInternetCapability = true,
            isValidated = true,
            isVpnActive = false
        )
    }

    private fun createReferenceNetworkState(): NetworkState {
        return NetworkState(
            networkId = 101L,
            transport = NetworkTransport.WIFI,
            hasInternetCapability = true,
            isValidated = true,
            isVpnActive = false,
            revision = 1L
        )
    }
}