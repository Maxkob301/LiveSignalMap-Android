package com.livesignalmap.mobile.data.speedtest.ndt7

import com.google.gson.JsonParseException
import com.google.gson.JsonParser
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.time.Instant
import java.util.Base64

internal fun isNdt7UrlExpired(url: String, now: Instant): Boolean {
    val token = url.replaceFirst("wss://", "https://")
        .toHttpUrlOrNull()?.queryParameter("access_token") ?: return false
    val parts = token.split('.', limit = 4)
    if (parts.size != 3 || parts.any { it.isEmpty() }) return false

    // Используем exp только как подсказку для обновления URL. Подпись проверяет сервер.
    val expiry = try {
        val payload = Base64.getUrlDecoder().decode(parts[1]).decodeToString()
        val claims = JsonParser.parseString(payload)
        if (!claims.isJsonObject) return false
        val exp = claims.asJsonObject.get("exp") ?: return false
        if (!exp.isJsonPrimitive || !exp.asJsonPrimitive.isNumber) return false
        exp.asBigDecimal
    } catch (_: IllegalArgumentException) {
        return false
    } catch (_: JsonParseException) {
        return false
    }
    val nowSeconds = now.epochSecond.toBigDecimal() + now.nano.toBigDecimal().movePointLeft(9)
    return expiry <= nowSeconds
}
