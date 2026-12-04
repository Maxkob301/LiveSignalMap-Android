package com.livesignalmap.mobile.data.local

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

internal val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE measurements_v2 (
                id TEXT NOT NULL PRIMARY KEY,
                networkType TEXT NOT NULL,
                downloadSpeed REAL NOT NULL,
                uploadSpeed REAL NOT NULL,
                latencyMs REAL,
                bssid TEXT,
                rssi INTEGER,
                operator TEXT,
                auditoriumId INTEGER,
                createdAt INTEGER NOT NULL,
                syncStatus TEXT NOT NULL,
                capturedByApp INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )
        // В v1 задержка задана целыми миллисекундами. Источник старых строк не подтверждён.
        db.execSQL(
            """
            INSERT INTO measurements_v2 (
                id, networkType, downloadSpeed, uploadSpeed, latencyMs, bssid, rssi,
                operator, auditoriumId, createdAt, syncStatus
            )
            SELECT id, networkType, downloadSpeed, uploadSpeed, CAST(ping AS REAL), bssid, rssi,
                operator, auditoriumId, createdAt, syncStatus
            FROM measurements
            """.trimIndent()
        )
        db.execSQL("DROP TABLE measurements")
        db.execSQL("ALTER TABLE measurements_v2 RENAME TO measurements")
    }
}

internal val MIGRATION_2_3 = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE measurements ADD COLUMN campusLocationStatus TEXT")
        db.execSQL("ALTER TABLE measurements ADD COLUMN localOnlyReason TEXT")
    }
}

internal val MIGRATION_3_4 = object : Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE measurements ADD COLUMN serverMappingStatus TEXT")
        db.execSQL("ALTER TABLE measurements ADD COLUMN syncFailure TEXT")
        db.execSQL("ALTER TABLE measurements ADD COLUMN syncAttempts INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE measurements ADD COLUMN nextSyncAttemptAt INTEGER NOT NULL DEFAULT 0")
        db.execSQL(
            "CREATE INDEX index_measurements_syncStatus_nextSyncAttemptAt_createdAt " +
                "ON measurements (syncStatus, nextSyncAttemptAt, createdAt)"
        )
    }
}
