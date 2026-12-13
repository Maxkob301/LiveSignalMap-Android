package com.livesignalmap.mobile.domain.model

enum class MeasurementMappingStatus {
    MAPPED,
    UNMAPPED
}

enum class MeasurementSyncFailure(val canRetryManually: Boolean) {
    INVALID_MEASUREMENT(false),
    INVALID_INSTALLATION_ID(false),
    ID_CONFLICT(false),
    AUDITORIUM_NOT_FOUND(false),
    AUTHORIZATION(false),
    ENDPOINT_UNAVAILABLE(false),
    NON_RETRYABLE_HTTP(false),
    TEMPORARY_SERVER_ERROR(true),
    RATE_LIMITED(true),
    NETWORK_ERROR(true),
    INVALID_RECEIPT(true),
    SERVER_ERROR(true),
    UNCONFIRMED(true)
}
