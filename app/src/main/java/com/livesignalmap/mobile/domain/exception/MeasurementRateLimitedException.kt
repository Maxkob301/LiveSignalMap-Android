package com.livesignalmap.mobile.domain.exception

import java.io.IOException
import java.time.Duration

internal class MeasurementRateLimitedException(
    val retryAfter: Duration?,
    cause: IOException? = null
) : IOException("Measurement rate limited", cause)
