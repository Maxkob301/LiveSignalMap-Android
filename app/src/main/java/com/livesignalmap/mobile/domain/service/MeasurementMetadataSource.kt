package com.livesignalmap.mobile.domain.service

import com.livesignalmap.mobile.domain.model.MeasurementMetadata
import com.livesignalmap.mobile.domain.model.NetworkState

interface MeasurementMetadataSource {
    /** Подготавливает начальный снимок и освобождает ресурсы после выхода из операции. */
    suspend fun <T> withSession(
        network: NetworkState,
        operation: suspend (Session) -> T
    ): T

    fun interface Session {
        /** Проверяет согласованность перед завершением замера. */
        suspend fun verify(): MeasurementMetadata
    }
}
