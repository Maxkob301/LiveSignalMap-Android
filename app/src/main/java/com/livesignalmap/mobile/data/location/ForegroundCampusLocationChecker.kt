package com.livesignalmap.mobile.data.location

import com.livesignalmap.mobile.domain.model.CampusLocationCheck
import com.livesignalmap.mobile.domain.model.LocalOnlyReason
import com.livesignalmap.mobile.domain.service.CampusLocationChecker
import kotlinx.coroutines.withTimeoutOrNull

internal class ForegroundCampusLocationChecker(
    private val unavailableReason: () -> LocalOnlyReason?,
    private val requestFix: suspend () -> CampusFix?,
    private val elapsedMillis: () -> Long,
    private val timeoutMillis: Long = 10_000L
) : CampusLocationChecker {
    override suspend fun check(): CampusLocationCheck {
        unavailableReason()?.let { return CampusLocationCheck.unknown(it) }
        return withTimeoutOrNull(timeoutMillis) {
            val fix = requestFix()
            val issue = unavailableReason()
            when {
                issue != null -> CampusLocationCheck.unknown(issue)
                fix == null -> CampusLocationCheck.unknown(LocalOnlyReason.LOCATION_UNAVAILABLE)
                else -> StromynkaCampusZone.evaluate(fix, elapsedMillis())
            }
        } ?: CampusLocationCheck.unknown(LocalOnlyReason.LOCATION_TIMEOUT)
    }
}
