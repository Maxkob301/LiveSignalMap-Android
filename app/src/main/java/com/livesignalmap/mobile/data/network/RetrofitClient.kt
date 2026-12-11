package com.livesignalmap.mobile.data.network

import com.google.gson.GsonBuilder
import com.livesignalmap.mobile.BuildConfig
import okhttp3.OkHttpClient
import okhttp3.RequestBody
import okio.BufferedSink
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import java.util.concurrent.TimeUnit

object RetrofitClient {
    private val client = OkHttpClient.Builder()
        .apply {
            if (BuildConfig.DEBUG) {
                addInterceptor(HttpLoggingInterceptor().apply {
                    level = HttpLoggingInterceptor.Level.BODY
                })
            }
        }
        .build()

    val apiService: ApiService by lazy {
        Retrofit.Builder()
            .baseUrl(BuildConfig.LIVE_SIGNAL_MAP_BASE_URL)
            .client(client)
            .addConverterFactory(GsonConverterFactory.create())
            .build()
            .create(ApiService::class.java)
    }




    // Измерения содержат сетевые метаданные, поэтому тела запросов и ответов не журналируются.
    internal val measurementApi: MeasurementApi by lazy {
        Retrofit.Builder()
            .baseUrl(BuildConfig.LIVE_SIGNAL_MAP_BASE_URL)
            .client(newMeasurementHttpClient())
            .addConverterFactory(GsonConverterFactory.create(GsonBuilder().serializeNulls().create()))
            .build()
            .create(MeasurementApi::class.java)
    }

}

internal fun newMeasurementHttpClient(): OkHttpClient = OkHttpClient.Builder()
    .callTimeout(25, TimeUnit.SECONDS)
    .followRedirects(false)
    .retryOnConnectionFailure(false)
    .addInterceptor { chain ->
        val request = chain.request()
        val body = requireNotNull(request.body)
        val retryAfter = MeasurementRetryAfter()
        // Даже 503 с Retry-After: 0 должен пройти через счётчик попыток и backoff в Room.
        val singleAttempt = object : RequestBody() {
            override fun contentType() = body.contentType()
            override fun contentLength() = body.contentLength()
            override fun isOneShot() = true
            override fun writeTo(sink: BufferedSink) = body.writeTo(sink)
        }
        val response = chain.proceed(
            request.newBuilder()
                .tag(MeasurementRetryAfter::class.java, retryAfter)
                .method(request.method, singleAttempt)
                .build()
        )
        retryAfter.original?.let { response.newBuilder().header("Retry-After", it).build() } ?: response
    }
    .addNetworkInterceptor { chain ->
        val request = chain.request()
        val response = chain.proceed(request)
        val header = response.header("Retry-After")
        if (response.code == 503 && header != null) {
            // OkHttp 4.12 читает числовой Retry-After как Int до проверки isOneShot.
            requireNotNull(request.tag(MeasurementRetryAfter::class.java)).original = header
            response.newBuilder().removeHeader("Retry-After").build()
        } else {
            response
        }
    }
    .build()

private class MeasurementRetryAfter(var original: String? = null)
