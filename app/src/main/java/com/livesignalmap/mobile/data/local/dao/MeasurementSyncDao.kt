package com.livesignalmap.mobile.data.local.dao

import androidx.room.Dao
import androidx.room.Query
import com.livesignalmap.mobile.data.local.entity.MeasurementEntity
import com.livesignalmap.mobile.domain.model.MeasurementMappingStatus
import com.livesignalmap.mobile.domain.model.MeasurementSyncFailure
import com.livesignalmap.mobile.domain.model.MeasurementSyncStatus

private const val VERIFIED = "capturedByApp = 1 AND campusLocationStatus = 'INSIDE'"
private const val PENDING = "syncStatus = 'PENDING' AND " + VERIFIED

@Dao
internal interface MeasurementSyncDao {
    @Query("""
        SELECT * FROM measurements WHERE $PENDING AND nextSyncAttemptAt <= :now
        ORDER BY nextSyncAttemptAt, createdAt, id LIMIT :limit
    """)
    suspend fun getDue(now: Long, limit: Int): List<MeasurementEntity>

    @Query("SELECT MIN(nextSyncAttemptAt) FROM measurements WHERE $PENDING")
    suspend fun getNextAttemptAt(): Long?

    @Query("""
        UPDATE measurements SET syncAttempts = syncAttempts + 1, nextSyncAttemptAt = :recoverAt
        WHERE id = :id AND $PENDING AND syncAttempts = :previousAttempts AND nextSyncAttemptAt <= :now
    """)
    suspend fun claim(id: String, previousAttempts: Int, now: Long, recoverAt: Long): Int

    @Query("""
        UPDATE measurements SET syncAttempts = :previousAttempts, nextSyncAttemptAt = :previousDue
        WHERE id = :id AND $PENDING AND syncAttempts = :claimedAttempt
    """)
    suspend fun release(id: String, claimedAttempt: Int, previousAttempts: Int, previousDue: Long): Int

    @Query("""
        UPDATE measurements SET syncStatus = :status, serverMappingStatus = :mappingStatus,
            syncFailure = :failure, nextSyncAttemptAt = :nextAttemptAt
        WHERE id = :id AND $PENDING AND syncAttempts = :attempt
    """)
    suspend fun finish(
        id: String,
        attempt: Int,
        status: MeasurementSyncStatus,
        mappingStatus: MeasurementMappingStatus?,
        failure: MeasurementSyncFailure?,
        nextAttemptAt: Long
    ): Int

    @Query("""
        UPDATE measurements SET syncStatus = 'PENDING', syncAttempts = 0,
            syncFailure = NULL
        WHERE id = :id AND $VERIFIED AND syncStatus = 'FAILED' AND syncFailure = :failure
    """)
    suspend fun requeue(id: String, failure: MeasurementSyncFailure): Int
}
