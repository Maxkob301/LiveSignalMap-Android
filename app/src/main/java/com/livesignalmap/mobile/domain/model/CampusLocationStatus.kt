package com.livesignalmap.mobile.domain.model

enum class CampusLocationStatus {
    INSIDE,
    OUTSIDE,
    UNKNOWN
}

enum class LocalOnlyReason {
    OUTSIDE_CAMPUS,
    LOCATION_PERMISSION,
    LOCATION_DISABLED,
    LOCATION_UNAVAILABLE,
    LOCATION_TIMEOUT,
    LOCATION_STALE,
    LOCATION_ACCURACY,
    NETWORK_METADATA,
    INVALID_SPEEDS,
    DEMO_MODE,
    LOCATION_PROVIDER_UNAVAILABLE,
    LOCATION_NO_COORDINATES,
    LOCATION_NEAR_BOUNDARY,
    LOCATION_CONFLICT
}

data class CampusLocationCheck(
    val status: CampusLocationStatus,
    val reason: LocalOnlyReason?,
    private val validUntilMillis: Long? = null
) {
    fun at(elapsedMillis: Long): CampusLocationCheck =
        if (validUntilMillis != null && elapsedMillis > validUntilMillis) {
            unknown(LocalOnlyReason.LOCATION_STALE)
        } else {
            this
        }

    companion object {
        fun unknown(reason: LocalOnlyReason) = CampusLocationCheck(CampusLocationStatus.UNKNOWN, reason)
    }
}
