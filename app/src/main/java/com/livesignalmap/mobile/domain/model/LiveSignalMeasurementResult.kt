package com.livesignalmap.mobile.domain.model

import java.time.Instant

data class LiveSignalMeasurementResult(
    val speedTest: SpeedTestResult,
    val transport: NetworkTransport,
    val metadata: MeasurementMetadata,
    val auditoriumId: Long?,
    val startedAt: Instant,
    val campusLocationStatus: CampusLocationStatus,
    val campusLocationReason: LocalOnlyReason?
)
