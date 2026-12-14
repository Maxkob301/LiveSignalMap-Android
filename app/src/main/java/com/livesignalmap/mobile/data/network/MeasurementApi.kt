package com.livesignalmap.mobile.data.network

import com.livesignalmap.mobile.data.model.MobileMeasurementRequestDto
import com.livesignalmap.mobile.data.model.MeasurementReceiptDto
import com.livesignalmap.mobile.data.model.WifiMeasurementRequestDto
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.Header
import retrofit2.http.POST

internal interface MeasurementApi {
    @POST("api/v2/measurements/wifi")
    suspend fun postWifi(
        @Header("X-Installation-Id") installationId: String,
        @Body request: WifiMeasurementRequestDto
    ): Response<MeasurementReceiptDto>

    @POST("api/v2/measurements/mobile")
    suspend fun postMobile(
        @Header("X-Installation-Id") installationId: String,
        @Body request: MobileMeasurementRequestDto
    ): Response<MeasurementReceiptDto>
}
