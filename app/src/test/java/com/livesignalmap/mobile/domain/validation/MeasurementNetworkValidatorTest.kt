package com.livesignalmap.mobile.domain.validation

import com.livesignalmap.mobile.domain.model.MeasurementNetworkValidationResult
import com.livesignalmap.mobile.domain.model.NetworkState
import com.livesignalmap.mobile.domain.model.NetworkTransport
import org.junit.Assert.assertEquals
import org.junit.Test

class MeasurementNetworkValidatorTest {

    @Test
    fun allowsValidWifiConnection() {
        assertValidationResult(
            state = createValidWifiState(),
            expected = MeasurementNetworkValidationResult.ALLOWED
        )
    }

    @Test
    fun allowsValidCellularConnection() {
        val state = createValidWifiState().copy(
            transport = NetworkTransport.CELLULAR
        )

        assertValidationResult(
            state = state,
            expected = MeasurementNetworkValidationResult.ALLOWED
        )
    }

    @Test
    fun rejectsWifiWithActiveVpn() {
        val state = createValidWifiState().copy(
            isVpnActive = true
        )

        assertValidationResult(
            state = state,
            expected = MeasurementNetworkValidationResult.VPN_ACTIVE
        )
    }

    @Test
    fun rejectsCellularWithActiveVpn() {
        val state = createValidWifiState().copy(
            transport = NetworkTransport.CELLULAR,
            isVpnActive = true
        )

        assertValidationResult(
            state = state,
            expected = MeasurementNetworkValidationResult.VPN_ACTIVE
        )
    }

    @Test
    fun rejectsDisconnectedState() {
        assertValidationResult(
            state = NetworkState.DISCONNECTED,
            expected = MeasurementNetworkValidationResult.NO_CONNECTION
        )
    }

    @Test
    fun rejectsUnknownState() {
        assertValidationResult(
            state = NetworkState.UNKNOWN,
            expected = MeasurementNetworkValidationResult.UNKNOWN_NETWORK
        )
    }

    @Test
    fun rejectsNetworkWithUnknownCapabilities() {
        val state = NetworkState.UNKNOWN.copy(
            networkId = 101L
        )

        assertValidationResult(
            state = state,
            expected = MeasurementNetworkValidationResult.UNKNOWN_NETWORK
        )
    }

    @Test
    fun rejectsNetworkWithoutIdentifier() {
        val state = createValidWifiState().copy(
            networkId = null
        )

        assertValidationResult(
            state = state,
            expected = MeasurementNetworkValidationResult.UNKNOWN_NETWORK
        )
    }

    @Test
    fun rejectsEthernetConnection() {
        val state = createValidWifiState().copy(
            transport = NetworkTransport.ETHERNET
        )

        assertValidationResult(
            state = state,
            expected = MeasurementNetworkValidationResult.UNSUPPORTED_TRANSPORT
        )
    }

    @Test
    fun rejectsOtherTransport() {
        val state = createValidWifiState().copy(
            transport = NetworkTransport.OTHER
        )

        assertValidationResult(
            state = state,
            expected = MeasurementNetworkValidationResult.UNSUPPORTED_TRANSPORT
        )
    }

    @Test
    fun rejectsNetworkWithoutInternetCapability() {
        val state = createValidWifiState().copy(
            hasInternetCapability = false
        )

        assertValidationResult(
            state = state,
            expected = MeasurementNetworkValidationResult.NO_INTERNET
        )
    }

    @Test
    fun rejectsNetworkWithoutValidation() {
        val state = createValidWifiState().copy(
            isValidated = false
        )

        assertValidationResult(
            state = state,
            expected = MeasurementNetworkValidationResult.NO_INTERNET
        )
    }

    @Test
    fun vpnCheckHasPriorityOverInternetCheck() {
        val state = createValidWifiState().copy(
            isVpnActive = true,
            hasInternetCapability = false,
            isValidated = false
        )

        assertValidationResult(
            state = state,
            expected = MeasurementNetworkValidationResult.VPN_ACTIVE
        )
    }

    @Test
    fun vpnCheckHasPriorityOverTransportCheck() {
        val state = createValidWifiState().copy(
            transport = NetworkTransport.OTHER,
            isVpnActive = true
        )

        assertValidationResult(
            state = state,
            expected = MeasurementNetworkValidationResult.VPN_ACTIVE
        )
    }

    @Test
    fun revisionDoesNotAffectNetworkValidation() {
        val state = createValidWifiState().copy(
            revision = 100L
        )

        assertValidationResult(
            state = state,
            expected = MeasurementNetworkValidationResult.ALLOWED
        )
    }

    private fun createValidWifiState(): NetworkState {
        return NetworkState(
            networkId = 101L,
            transport = NetworkTransport.WIFI,
            hasInternetCapability = true,
            isValidated = true,
            isVpnActive = false
        )
    }

    /**
     * Проверяет соответствие фактического результата
     * валидации ожидаемому результату.
     */
    private fun assertValidationResult(
        state: NetworkState,
        expected: MeasurementNetworkValidationResult
    ) {
        val actual = MeasurementNetworkValidator.validate(state)

        assertEquals(expected, actual)
    }
}