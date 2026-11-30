package com.livesignalmap.mobile.data.speedtest.ndt7

import okhttp3.OkHttpClient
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
            .build()
    }
}