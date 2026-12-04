package com.livesignalmap.mobile.data.speedtest.ndt7

import okhttp3.OkHttpClient
import okhttp3.Protocol
import java.util.concurrent.TimeUnit

internal object Ndt7HttpClientFactory {

    fun create(): OkHttpClient {
        return OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .followRedirects(false)
            .followSslRedirects(false)
            .retryOnConnectionFailure(false)
            // HTTP/1.1 исключает повтор при 421 из-за объединения соединений HTTP/2.
            .protocols(listOf(Protocol.HTTP_1_1))
            .addNetworkInterceptor { chain ->
                val response = chain.proceed(chain.request())
                // OkHttp 4.12.0 повторяет 503 с нулевой задержкой независимо от настройки повторов.
                val retryAfter = response.header("Retry-After")
                if (response.code == 503 && retryAfter != null &&
                    retryAfter.isNotEmpty() && retryAfter.all { it == '0' }
                ) {
                    response.newBuilder().removeHeader("Retry-After").build()
                } else {
                    response
                }
            }
            .build()
    }
}
