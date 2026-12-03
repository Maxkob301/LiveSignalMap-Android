package com.livesignalmap.mobile.domain.validation

import com.livesignalmap.mobile.domain.model.MeasurementNetworkValidationResult
import com.livesignalmap.mobile.domain.model.NetworkState
import com.livesignalmap.mobile.domain.model.NetworkTransport

object MeasurementNetworkValidator {

    /**
     * Проверяет допустимость выполнения измерения скорости
     * на основании текущих характеристик сетевого подключения.
     */
    fun validate(
        state: NetworkState
    ): MeasurementNetworkValidationResult {

        return when {
            state.isVpnActive ->
                MeasurementNetworkValidationResult.VPN_ACTIVE

            state.transport == NetworkTransport.NONE ->
                MeasurementNetworkValidationResult.NO_CONNECTION

            state.transport == NetworkTransport.UNKNOWN ->
                MeasurementNetworkValidationResult.UNKNOWN_NETWORK

            state.networkId == null ->
                MeasurementNetworkValidationResult.UNKNOWN_NETWORK

            state.transport != NetworkTransport.WIFI &&
                    state.transport != NetworkTransport.CELLULAR ->
                MeasurementNetworkValidationResult.UNSUPPORTED_TRANSPORT

            !state.hasInternetCapability || !state.isValidated ->
                MeasurementNetworkValidationResult.NO_INTERNET

            else ->
                MeasurementNetworkValidationResult.ALLOWED
        }
    }
}