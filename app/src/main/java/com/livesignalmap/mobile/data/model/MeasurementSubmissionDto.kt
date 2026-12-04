package com.livesignalmap.mobile.data.model

import com.google.gson.JsonDeserializationContext
import com.google.gson.JsonDeserializer
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParseException
import com.google.gson.annotations.JsonAdapter
import com.livesignalmap.mobile.domain.model.MeasurementMappingStatus
import java.lang.reflect.Type
import java.time.Instant
import java.time.format.DateTimeParseException
import java.util.UUID

internal data class WifiMeasurementRequestDto(
    val clientMeasurementId: String,
    val measuredAt: String,
    val downloadSpeed: Double,
    val uploadSpeed: Double,
    val latencyMs: Double?,
    val bssid: String,
    val rssi: Int?
)

internal data class MobileMeasurementRequestDto(
    val clientMeasurementId: String,
    val measuredAt: String,
    val downloadSpeed: Double,
    val uploadSpeed: Double,
    val latencyMs: Double?,
    val operator: String,
    val auditoriumId: Long
)

@JsonAdapter(MeasurementReceiptDeserializer::class)
internal data class MeasurementReceiptDto(
    val clientMeasurementId: UUID,
    val id: Long,
    val measuredAt: Instant,
    val receivedAt: Instant,
    val auditoriumId: Long?,
    val mappingStatus: MeasurementMappingStatus
)

internal class MeasurementReceiptDeserializer : JsonDeserializer<MeasurementReceiptDto> {
    override fun deserialize(
        json: JsonElement,
        type: Type,
        context: JsonDeserializationContext
    ): MeasurementReceiptDto {
        if (!json.isJsonObject) invalidReceipt()
        val body = json.asJsonObject
        val uuid = body.readString("clientMeasurementId")
        val status = when (body.readString("mappingStatus")) {
            "MAPPED" -> MeasurementMappingStatus.MAPPED
            "UNMAPPED" -> MeasurementMappingStatus.UNMAPPED
            else -> invalidReceipt()
        }
        try {
            val parsed = UUID.fromString(uuid)
            if (!parsed.toString().equals(uuid, ignoreCase = true)) invalidReceipt()
            return MeasurementReceiptDto(
                clientMeasurementId = parsed,
                id = body.readId("id") ?: invalidReceipt(),
                measuredAt = body.readInstant("measuredAt"),
                receivedAt = body.readInstant("receivedAt"),
                auditoriumId = body.readId("auditoriumId"),
                mappingStatus = status
            )
        } catch (_: IllegalArgumentException) {
            invalidReceipt()
        } catch (_: DateTimeParseException) {
            invalidReceipt()
        }
    }

    private fun JsonObject.readString(name: String): String {
        val value = get(name) ?: invalidReceipt()
        if (!value.isJsonPrimitive || !value.asJsonPrimitive.isString) invalidReceipt()
        return value.asString
    }

    private fun JsonObject.readInstant(name: String): Instant {
        val value = readString(name)
        if (!value.endsWith('Z')) invalidReceipt()
        return Instant.parse(value)
    }

    private fun JsonObject.readId(name: String): Long? {
        val value = get(name) ?: invalidReceipt()
        if (value.isJsonNull) return null
        if (!value.isJsonPrimitive || !value.asJsonPrimitive.isNumber) invalidReceipt()
        return value.asString.toLongOrNull()?.takeIf { it > 0 } ?: invalidReceipt()
    }

    private fun invalidReceipt(): Nothing = throw JsonParseException("Некорректное подтверждение измерения")
}
