package com.livesignalmap.mobile.domain.model

import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneOffset

enum class MeasurementPeriod(private val duration: Duration?) {
    LAST_24_HOURS(Duration.ofHours(24)),
    LAST_7_DAYS(Duration.ofDays(7)),
    LAST_30_DAYS(Duration.ofDays(30)),
    ALL_TIME(null);

    fun endingAt(now: Instant) = MeasurementInterval(
        from = startAt(now) ?: HISTORY_QUERY_START,
        to = now
    )

    fun startAt(now: Instant): Instant? = duration?.let(now::minus)

    private companion object {
        // API v2 принимает даты UTC начиная с года 1. В legacy время задаёт сервер при записи.
        val HISTORY_QUERY_START: Instant =
            LocalDateTime.of(1, 1, 1, 0, 0).toInstant(ZoneOffset.UTC)
    }
}

data class MeasurementInterval(val from: Instant, val to: Instant)
