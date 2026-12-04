
package com.livesignalmap.mobile.data.repository

import com.livesignalmap.mobile.data.local.dao.MeasurementDao
import com.livesignalmap.mobile.data.local.entity.MeasurementEntity
import com.livesignalmap.mobile.domain.model.MeasurementSyncStatus
import com.livesignalmap.mobile.domain.model.CampusLocationStatus
import kotlinx.coroutines.flow.Flow
import java.util.logging.Logger

class MeasurementRepository(
    private val measurementDao: MeasurementDao,
    private val onPendingSaved: () -> Unit = {}
) {

    val measurements: Flow<List<MeasurementEntity>> =
        measurementDao.observeAll()

    suspend fun saveMeasurement(
        measurement: MeasurementEntity
    ) {
        measurementDao.insert(measurement)
        if (measurement.syncStatus == MeasurementSyncStatus.PENDING && measurement.capturedByApp &&
            measurement.campusLocationStatus == CampusLocationStatus.INSIDE
        ) {
            try {
                onPendingSaved()
            } catch (e: Exception) {
                // Сохранённая строка будет найдена при восстановлении фоновой работы.
                Logger.getLogger(MeasurementRepository::class.java.name)
                    .warning("Не удалось запланировать отправку измерения: ${e.javaClass.simpleName}")
            }
        }
    }

    suspend fun getPendingMeasurements(): List<MeasurementEntity> {
        return measurementDao.getPending()
    }

    suspend fun getMeasurementById(
        id: String
    ): MeasurementEntity? {
        return measurementDao.getById(id)
    }

    suspend fun updateSyncStatus(
        id: String,
        status: MeasurementSyncStatus
    ) {
        measurementDao.updateSyncStatus(id, status)
    }
}
