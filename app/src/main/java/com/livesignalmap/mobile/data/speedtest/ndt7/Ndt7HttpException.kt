package com.livesignalmap.mobile.data.speedtest.ndt7

import okhttp3.Response
import java.io.IOException
import java.time.Duration
import java.time.Instant

internal class Ndt7HttpException(
    messagePrefix: String,
    response: Response,
    originalError: Throwable? = null
) : IOException("$messagePrefix ${response.code}") {
    val statusCode = response.code
    // Фраза HTTP-статуса может содержать URL или токен, поэтому сохраняем только тип ошибки.
    val originalErrorType = originalError?.javaClass?.simpleName

    private val retryAfter = response.header("Retry-After")
    private val retryAfterDate = response.headers.getDate("Retry-After")?.toInstant()

    fun retryAt(now: Instant): Instant? {
        val value = retryAfter?.trim() ?: return null
        if (value.isNotEmpty() && value.all { it in '0'..'9' }) {
            val seconds = value.trimStart('0').ifEmpty { "0" }.toLongOrNull() ?: Long.MAX_VALUE
            return now.plusSeconds(minOf(seconds, Duration.between(now, Instant.MAX).seconds))
        }
        return retryAfterDate
    }
}
