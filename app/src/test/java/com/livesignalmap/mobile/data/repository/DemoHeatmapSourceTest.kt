package com.livesignalmap.mobile.data.repository

import com.livesignalmap.mobile.data.FloorMapLoader
import com.livesignalmap.mobile.data.FloorPlanCatalog
import com.livesignalmap.mobile.domain.model.MeasurementPeriod
import com.livesignalmap.mobile.ui.mapper.HeatmapColorMapper
import com.livesignalmap.mobile.ui.theme.HeatmapColors
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class DemoHeatmapSourceTest {
    private fun readAsset(name: String) = File("src/main/assets", name).readText()
    private fun source() = DemoHeatmapSource { readAsset("demo_auditoriums.tsv") }

    @Test
    fun localSnapshotsAreReproducibleAndPeriodsHaveDifferentCounts() = runTest {
        val recent = source().load(MeasurementPeriod.LAST_24_HOURS)
        assertEquals(recent, source().load(MeasurementPeriod.LAST_24_HOURS))
        val older = source().load(MeasurementPeriod.LAST_30_DAYS)
        assertEquals(recent.directory, older.directory)
        assertTrue(recent.wifi.zip(older.wifi).all { (short, long) ->
            short == long.copy(measurementCount = short.measurementCount) &&
                short.measurementCount < long.measurementCount
        })
    }

    @Test
    fun demoMobileTotalsMatchDisjointEqualWeightOperatorGroups() = runTest {
        for (period in MeasurementPeriod.entries) {
            val snapshot = source().load(period)
            assertTrue(snapshot.wifi.any { it.medianRssi == null })
            assertTrue(snapshot.wifi.any { it.medianRssi != null })
            assertTrue(snapshot.mobile.any { it.medianLatencyMs == null })
            assertTrue(snapshot.mobile.mapNotNull { it.operator }.distinct().size > 1)
            for (rows in snapshot.mobile.groupBy { it.auditoriumId }.values) {
                val overall = rows.single { it.operator == null }
                val operators = rows.filter { it.operator != null }
                assertTrue(operators.isNotEmpty())
                assertEquals(operators.sumOf { it.measurementCount }, overall.measurementCount)
                assertEquals(operators.sumOf { it.installationCount }, overall.installationCount)
                assertTrue(overall.installationCount in 3..overall.measurementCount)
                assertEquals(1, operators.map { it.installationCount }.distinct().size)
                assertEquals(requireNotNull(overall.medianDownloadSpeed),
                    operators.map { requireNotNull(it.medianDownloadSpeed) }.average(), 1e-9)
                assertEquals(requireNotNull(overall.medianUploadSpeed),
                    operators.map { requireNotNull(it.medianUploadSpeed) }.average(), 1e-9)
                assertTrue(operators.all { it.medianLatencyMs == overall.medianLatencyMs })
            }
        }
    }

    @Test
    fun bothLayersUseExistingRegionsAcrossFourFloorsAndShareMultipartRoomStatistics() = runTest {
        val catalog = FloorMapLoader.loadCatalog(FloorPlanCatalog.entries, ::readAsset)
        assertTrue(catalog.errors.toString(), catalog.errors.isEmpty())
        val snapshot = source().load(MeasurementPeriod.ALL_TIME)
        val floorsByRegion = catalog.plans.values.flatMap { plan ->
            plan.regions.map { it.id to plan.key.floor }
        }.toMap()
        assertEquals(359, snapshot.directory.map { it.regionId }.distinct().size)
        assertEquals(297, snapshot.directory.map { it.roomCode }.distinct().size)
        assertTrue(snapshot.directory.all { it.regionId in floorsByRegion })
        val wifi = HeatmapColorMapper.forAggregates(snapshot.wifi, snapshot.directory)
        val mobile = HeatmapColorMapper.forAggregates(snapshot.mobile.filter { it.operator == null }, snapshot.directory)
        val qualityColors = setOf(HeatmapColors.Good, HeatmapColors.Medium, HeatmapColors.Poor)
        for (floor in 1..4) {
            val regions = snapshot.directory.filter { floorsByRegion[it.regionId] == floor }
            assertEquals(qualityColors, regions.mapNotNull { wifi[it.regionId] }.toSet())
            assertEquals(qualityColors, regions.mapNotNull { mobile[it.regionId] }.toSet())
            assertTrue(regions.any { it.regionId !in wifi })
            assertTrue(regions.any { it.regionId !in mobile })
            assertTrue(regions.any { wifi[it.regionId] != mobile[it.regionId] })
        }
        val segments = snapshot.directory.filter { it.roomCode == "STR20-F2-R-1xs" }
        assertEquals(3, segments.size)
        val roomId = segments.map { it.auditoriumId }.distinct().single()
        assertEquals("№6", snapshot.wifi.single { it.auditoriumId == roomId }.auditoriumName)
        assertEquals("№6", snapshot.mobile.single { it.auditoriumId == roomId && it.operator == null }.auditoriumName)
        assertTrue(segments.map { wifi[it.regionId] }.distinct().single() in qualityColors)
        assertTrue(segments.map { mobile[it.regionId] }.distinct().single() in qualityColors)
    }
}
