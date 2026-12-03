package com.livesignalmap.mobile.domain.model

enum class MeasurementNetworkValidationResult {
    ALLOWED,
    VPN_ACTIVE,
    NO_CONNECTION,
    UNKNOWN_NETWORK,
    UNSUPPORTED_TRANSPORT,
    NO_INTERNET
}