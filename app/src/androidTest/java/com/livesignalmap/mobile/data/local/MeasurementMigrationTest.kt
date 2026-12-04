package com.livesignalmap.mobile.data.local

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.livesignalmap.mobile.data.local.entity.MeasurementEntity
import com.livesignalmap.mobile.domain.model.MeasurementSyncStatus
import com.livesignalmap.mobile.domain.model.CampusLocationStatus
import org.junit.Assert.assertNull
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class MeasurementMigrationTest {
    @Test
    fun keepsV1RowsAndStatusesButExcludesUnverifiedRowsFromPendingQueue() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "measurement-migration-${UUID.randomUUID()}.db"
        try {
            context.openOrCreateDatabase(name, Context.MODE_PRIVATE, null).use { db ->
                // Схема и идентификатор Room из экспортированной версии 1.
                db.execSQL(
                    """
                    CREATE TABLE measurements (
                        id TEXT NOT NULL PRIMARY KEY, networkType TEXT NOT NULL,
                        downloadSpeed REAL NOT NULL, uploadSpeed REAL NOT NULL, ping INTEGER NOT NULL,
                        bssid TEXT, rssi INTEGER, operator TEXT, auditoriumId INTEGER,
                        createdAt INTEGER NOT NULL, syncStatus TEXT NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE TABLE room_master_table (id INTEGER PRIMARY KEY, identity_hash TEXT)")
                db.execSQL("INSERT INTO room_master_table VALUES (42, 'b8aa838d40b2dcb75ab87f1e11db532e')")
                db.execSQL(
                    """
                    INSERT INTO measurements VALUES
                    ('test-legacy', 'WIFI', 45.125, 12.875, 23, 'aa:bb:cc:dd:ee:ff',
                        -65, NULL, 101, 1000000, 'PENDING'),
                    ('legacy-synced', 'MOBILE', 30.5, 5.25, 30, NULL,
                        NULL, 'TestOperator', NULL, 2000000, 'SYNCED')
                    """.trimIndent()
                )
                db.version = 1
            }

            val database = Room.databaseBuilder(context, AppDatabase::class.java, name)
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)
                .build()
            try {
                val dao = database.measurementDao()
                val legacy = MeasurementEntity(
                    id = "test-legacy",
                    networkType = "WIFI",
                    downloadSpeed = 45.125,
                    uploadSpeed = 12.875,
                    latencyMs = 23.0,
                    bssid = "aa:bb:cc:dd:ee:ff",
                    rssi = -65,
                    operator = null,
                    auditoriumId = 101L,
                    createdAt = 1_000_000L,
                    syncStatus = MeasurementSyncStatus.PENDING
                )
                assertEquals(legacy, dao.getById("test-legacy"))
                assertEquals(
                    legacy.copy(
                        id = "legacy-synced",
                        networkType = "MOBILE",
                        downloadSpeed = 30.5,
                        uploadSpeed = 5.25,
                        latencyMs = 30.0,
                        bssid = null,
                        rssi = null,
                        operator = "TestOperator",
                        auditoriumId = null,
                        createdAt = 2_000_000L,
                        syncStatus = MeasurementSyncStatus.SYNCED
                    ),
                    dao.getById("legacy-synced")
                )
                assertTrue(dao.getPending().isEmpty())

                val newMeasurement = legacy.copy(
                    id = UUID.randomUUID().toString(),
                    latencyMs = null,
                    capturedByApp = true,
                    campusLocationStatus = CampusLocationStatus.INSIDE
                )
                dao.insert(newMeasurement)
                assertEquals(listOf(newMeasurement), dao.getPending())
            } finally {
                database.close()
            }
        } finally {
            context.deleteDatabase(name)
        }
    }

    @Test
    fun opensInstalledV2AndExcludesItsPendingRowsFromQueue() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "measurement-v2-${UUID.randomUUID()}.db"
        try {
            context.openOrCreateDatabase(name, Context.MODE_PRIVATE, null).use { db ->
                // Схема и идентификатор Room из экспортированной версии 2.
                db.execSQL(
                    """
                    CREATE TABLE measurements (
                        id TEXT NOT NULL PRIMARY KEY, networkType TEXT NOT NULL,
                        downloadSpeed REAL NOT NULL, uploadSpeed REAL NOT NULL, latencyMs REAL,
                        bssid TEXT, rssi INTEGER, operator TEXT, auditoriumId INTEGER,
                        createdAt INTEGER NOT NULL, syncStatus TEXT NOT NULL,
                        capturedByApp INTEGER NOT NULL DEFAULT 0
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE TABLE room_master_table (id INTEGER PRIMARY KEY, identity_hash TEXT)")
                db.execSQL("INSERT INTO room_master_table VALUES (42, '43109c4d6f94b019d9fa87579584180d')")
                db.execSQL(
                    "INSERT INTO measurements VALUES " +
                        "('v2-captured', 'WIFI', 45.125, 12.875, 23.125, 'aa:bb:cc:dd:ee:ff', " +
                        "-65, NULL, 101, 1000000, 'PENDING', 1)"
                )
                db.version = 2
            }
            val database = Room.databaseBuilder(context, AppDatabase::class.java, name)
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)
                .build()
            try {
                val dao = database.measurementDao()
                val old = requireNotNull(dao.getById("v2-captured"))
                assertTrue(old.capturedByApp)
                assertEquals(MeasurementSyncStatus.PENDING, old.syncStatus)
                assertEquals(23.125, requireNotNull(old.latencyMs), 0.0)
                assertNull(old.campusLocationStatus)
                assertNull(old.localOnlyReason)
                assertTrue(dao.getPending().isEmpty())
            } finally {
                database.close()
            }
        } finally {
            context.deleteDatabase(name)
        }
    }

    @Test
    fun preservesVerifiedV3QueueAndInitializesDeliveryFields() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "measurement-v3-${UUID.randomUUID()}.db"
        try {
            context.openOrCreateDatabase(name, Context.MODE_PRIVATE, null).use { db ->
                db.execSQL(
                    """
                    CREATE TABLE measurements (
                        id TEXT NOT NULL PRIMARY KEY, networkType TEXT NOT NULL,
                        downloadSpeed REAL NOT NULL, uploadSpeed REAL NOT NULL, latencyMs REAL,
                        bssid TEXT, rssi INTEGER, operator TEXT, auditoriumId INTEGER,
                        createdAt INTEGER NOT NULL, syncStatus TEXT NOT NULL,
                        capturedByApp INTEGER NOT NULL DEFAULT 0, campusLocationStatus TEXT, localOnlyReason TEXT
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE TABLE room_master_table (id INTEGER PRIMARY KEY, identity_hash TEXT)")
                db.execSQL("INSERT INTO room_master_table VALUES (42, '083ce9c0c937413db31caae3efaac305')")
                db.execSQL(
                    """
                    INSERT INTO measurements VALUES
                    ('pending', 'WIFI', 45.125, 12.875, NULL, 'aa:bb:cc:dd:ee:ff',
                        -65, NULL, 101, 1000000, 'PENDING', 1, 'INSIDE', NULL),
                    ('unverified', 'WIFI', 45.125, 12.875, NULL, 'aa:bb:cc:dd:ee:ff',
                        -65, NULL, 101, 1000000, 'PENDING', 0, NULL, NULL),
                    ('local', 'WIFI', 45.125, 12.875, NULL, 'aa:bb:cc:dd:ee:ff',
                        -65, NULL, 101, 1000000, 'LOCAL_ONLY', 1, 'OUTSIDE', 'OUTSIDE_CAMPUS')
                    """.trimIndent()
                )
                db.version = 3
            }
            val database = Room.databaseBuilder(context, AppDatabase::class.java, name)
                .addMigrations(MIGRATION_3_4).build()
            try {
                val all = database.measurementDao()
                val queue = database.measurementSyncDao()
                val pending = queue.getDue(1, 10).single()
                assertEquals("pending", pending.id)
                assertEquals(0, pending.syncAttempts)
                assertEquals(0L, pending.nextSyncAttemptAt)
                assertNull(pending.serverMappingStatus)
                assertNull(pending.syncFailure)
                assertNull(pending.latencyMs)
                assertEquals(45.125, pending.downloadSpeed, 0.0)
                assertEquals(MeasurementSyncStatus.LOCAL_ONLY, all.getById("local")?.syncStatus)
                assertEquals(MeasurementSyncStatus.PENDING, all.getById("unverified")?.syncStatus)
                assertEquals(1, queue.claim("pending", 0, 1, 30001))
                assertEquals(0, queue.claim("pending", 0, 1, 30001))
                assertTrue(queue.getDue(30000, 10).isEmpty())
                assertEquals(30001L, queue.getNextAttemptAt())
            } finally {
                database.close()
            }
        } finally {
            context.deleteDatabase(name)
        }
    }

}
