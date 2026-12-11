package com.livesignalmap.mobile.ui.measurement

import com.livesignalmap.mobile.domain.model.LiveSignalMeasurementResult
import com.livesignalmap.mobile.domain.model.CampusLocationCheck
import com.livesignalmap.mobile.domain.model.LocalOnlyReason
import com.livesignalmap.mobile.domain.model.MeasurementSyncStatus
import java.time.Duration

sealed interface SpeedTestState {

    data object Idle : SpeedTestState

    class ConfirmMLabConsent internal constructor() : SpeedTestState

    data object CheckingLocation : SpeedTestState

    data class ConfirmLocal(val check: CampusLocationCheck) : SpeedTestState

    data object Running : SpeedTestState

    data object Saving : SpeedTestState

    data class QuotaReached(val retryAfter: Duration) : SpeedTestState

    data class Success(
        val result: LiveSignalMeasurementResult,
        val savedStatus: MeasurementSyncStatus?,
        val localOnlyReason: LocalOnlyReason?
    ) : SpeedTestState

    data class Error(
        val message: String
    ) : SpeedTestState
}
