package com.livesignalmap.mobile.data.repository

import com.livesignalmap.mobile.data.model.AuditoriumMapRegionDto
import com.livesignalmap.mobile.data.model.MobileHeatmapDto
import com.livesignalmap.mobile.data.model.WifiHeatmapDto
import com.livesignalmap.mobile.domain.model.MeasurementPeriod
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class DemoHeatmapSource(
    private val io: CoroutineDispatcher = Dispatchers.IO,
    readCatalog: () -> String
) {
    private val rooms by lazy {
        // TSV: stable room code, display name, then one or more region IDs.
        readCatalog().lineSequence().filter { it.isNotBlank() }.map { line ->
            val fields = line.split('\t')
            Room(fields[0], fields[1], fields.drop(2))
        }.sortedBy { it.code }.toList()
    }

    internal suspend fun load(period: MeasurementPeriod): Snapshot = withContext(io) {
        val directory = mutableListOf<AuditoriumMapRegionDto>()
        val wifi = mutableListOf<WifiHeatmapDto>()
        val mobile = mutableListOf<MobileHeatmapDto>()
        val countFactor = when (period) {
            MeasurementPeriod.LAST_24_HOURS -> 1
            MeasurementPeriod.LAST_7_DAYS -> 3
            MeasurementPeriod.LAST_30_DAYS -> 7
            MeasurementPeriod.ALL_TIME -> 12
        }
        rooms.forEachIndexed { index, room ->
            // Room codes are stable across server installations. The shared DTO join key is local to demo.
            val id = -(index + 1L)
            room.regionIds.mapTo(directory) { AuditoriumMapRegionDto(id, room.code, it) }
            val variation = Math.floorMod(room.code.hashCode(), 12)
            val hasMultipleRegions = room.regionIds.size > 1
            if (hasMultipleRegions || index % 11 != 0) {
                val base = wifiProfiles[index % wifiProfiles.size]
                wifi += WifiHeatmapDto(id, room.name, BUILDING, base.download + variation,
                    base.upload + variation / 3.0, base.ping + variation, (3L + variation) * countFactor)
            }
            if (hasMultipleRegions || index % 13 != 0) {
                val base = mobileProfiles[index % mobileProfiles.size]
                mobile += MobileHeatmapDto(id, room.name, BUILDING, "Демо-оператор", base.download + variation,
                    base.upload + variation / 4.0, base.ping + variation, (2L + variation) * countFactor)
            }
        }
        Snapshot(directory, wifi, mobile)
    }

    internal data class Snapshot(
        val directory: List<AuditoriumMapRegionDto>,
        val wifi: List<WifiHeatmapDto>,
        val mobile: List<MobileHeatmapDto>
    )

    private data class Room(val code: String, val name: String, val regionIds: List<String>)
    private data class Profile(val download: Double, val upload: Double, val ping: Double)

    private companion object {
        const val BUILDING = "Стромынка, 20"
        val wifiProfiles = listOf(Profile(72.0, 29.0, 13.0), Profile(27.0, 12.0, 31.0), Profile(4.0, 1.0, 95.0))
        val mobileProfiles = listOf(Profile(3.0, 1.5, 108.0), Profile(51.0, 17.0, 25.0), Profile(22.0, 6.0, 48.0))
    }
}
