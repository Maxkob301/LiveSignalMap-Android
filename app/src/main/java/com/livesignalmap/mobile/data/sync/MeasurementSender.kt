package com.livesignalmap.mobile.data.sync

import com.google.gson.JsonParseException
import com.google.gson.stream.MalformedJsonException
import com.livesignalmap.mobile.data.local.entity.MeasurementEntity
import com.livesignalmap.mobile.data.model.MeasurementReceiptDto
import com.livesignalmap.mobile.data.model.MobileMeasurementRequestDto
import com.livesignalmap.mobile.data.model.WifiMeasurementRequestDto
import com.livesignalmap.mobile.data.network.MeasurementApi
import com.livesignalmap.mobile.domain.model.MeasurementMappingStatus
import com.livesignalmap.mobile.domain.model.MeasurementSyncFailure
import com.livesignalmap.mobile.domain.model.MeasurementSyncFailure.*
import kotlinx.coroutines.CancellationException
import retrofit2.Response
import java.io.EOFException
import java.io.IOException
import java.time.Instant
import java.util.UUID

internal sealed interface DeliveryResult {
    data class Delivered(val mappingStatus: MeasurementMappingStatus) : DeliveryResult
    data class Rejected(val failure: MeasurementSyncFailure) : DeliveryResult
    data class Retry(val failure: MeasurementSyncFailure, val retryAfter: String? = null) : DeliveryResult
}

internal class MeasurementSender(private val api: MeasurementApi) {
    suspend fun send(row: MeasurementEntity, beforeDispatch: () -> Unit): DeliveryResult {
        val uuid = try {
            UUID.fromString(row.id).takeIf { it.toString().equals(row.id, ignoreCase = true) }
        } catch (_: IllegalArgumentException) {
            null
        }
        if (uuid == null || !row.downloadSpeed.isValidMetric() || !row.uploadSpeed.isValidMetric() ||
            row.latencyMs?.isValidMetric() == false
        ) {
            return DeliveryResult.Rejected(INVALID_MEASUREMENT)
        }

        val startedAt = Instant.ofEpochMilli(row.createdAt)
        val response = try {
            when (row.networkType) {
                "WIFI" -> {
                    val request = WifiMeasurementRequestDto(
                        row.id, startedAt.toString(), row.downloadSpeed, row.uploadSpeed, row.latencyMs,
                        row.bssid ?: return DeliveryResult.Rejected(INVALID_MEASUREMENT), row.rssi
                    )
                    beforeDispatch()
                    api.postWifi(request)
                }
                "MOBILE" -> {
                    val request = MobileMeasurementRequestDto(
                        row.id, startedAt.toString(), row.downloadSpeed, row.uploadSpeed, row.latencyMs,
                        row.operator ?: return DeliveryResult.Rejected(INVALID_MEASUREMENT),
                        row.auditoriumId ?: return DeliveryResult.Rejected(INVALID_MEASUREMENT)
                    )
                    beforeDispatch()
                    api.postMobile(request)
                }
                else -> return DeliveryResult.Rejected(INVALID_MEASUREMENT)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: JsonParseException) {
            return DeliveryResult.Retry(INVALID_RECEIPT)
        } catch (_: MalformedJsonException) {
            return DeliveryResult.Retry(INVALID_RECEIPT)
        } catch (_: EOFException) {
            // Обрыв ответа может произойти после фиксации измерения на сервере.
            return DeliveryResult.Retry(NETWORK_ERROR)
        } catch (_: IOException) {
            return DeliveryResult.Retry(NETWORK_ERROR)
        }

        return when (response.code()) {
            200, 201 -> validateReceipt(response.body(), row, uuid, startedAt)
            in 200..299 -> DeliveryResult.Retry(INVALID_RECEIPT)
            400 -> DeliveryResult.Rejected(INVALID_MEASUREMENT)
            401, 403 -> DeliveryResult.Rejected(AUTHORIZATION)
            404, 405 -> DeliveryResult.Rejected(ENDPOINT_UNAVAILABLE)
            409 -> DeliveryResult.Rejected(ID_CONFLICT)
            422 -> DeliveryResult.Rejected(AUDITORIUM_NOT_FOUND)
            429 -> retry(response, RATE_LIMITED)
            408, 502, 503, 504 -> retry(response, TEMPORARY_SERVER_ERROR)
            in 500..599 -> DeliveryResult.Rejected(SERVER_ERROR)
            else -> DeliveryResult.Rejected(NON_RETRYABLE_HTTP)
        }
    }

    private fun validateReceipt(
        receipt: MeasurementReceiptDto?,
        row: MeasurementEntity,
        uuid: UUID,
        startedAt: Instant
    ): DeliveryResult {
        if (receipt == null || receipt.clientMeasurementId != uuid || receipt.measuredAt != startedAt ||
            (receipt.mappingStatus == MeasurementMappingStatus.MAPPED) != (receipt.auditoriumId != null) ||
            row.networkType == "MOBILE" && receipt.auditoriumId != row.auditoriumId
        ) {
            return DeliveryResult.Retry(INVALID_RECEIPT)
        }
        return DeliveryResult.Delivered(receipt.mappingStatus)
    }

    private fun retry(response: Response<*>, failure: MeasurementSyncFailure) =
        DeliveryResult.Retry(failure, response.headers()["Retry-After"])

    private fun Double.isValidMetric() = isFinite() && this in 0.0..10_000.0
}
