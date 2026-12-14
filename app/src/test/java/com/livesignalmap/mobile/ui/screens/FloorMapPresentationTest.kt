package com.livesignalmap.mobile.ui.screens

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import com.livesignalmap.mobile.data.model.AuditoriumMapRegionDto
import com.livesignalmap.mobile.data.model.FloorCoordinates
import com.livesignalmap.mobile.data.model.FloorPlan
import com.livesignalmap.mobile.data.model.FloorPlanKey
import com.livesignalmap.mobile.data.model.FloorRegion
import com.livesignalmap.mobile.domain.model.MobileHeatmapAggregate
import com.livesignalmap.mobile.domain.model.WifiHeatmapAggregate
import com.livesignalmap.mobile.ui.mapper.HeatmapColorMapper
import com.livesignalmap.mobile.ui.theme.HeatmapColors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FloorMapPresentationTest {
    private val first = plan(1, 200f, 100f)
    private val second = plan(2, 100f, 220f)
    private val third = plan(3, 240f, 110f)
    private val plans = listOf(first, second, third)
    private val bindings = (1..3).map { AuditoriumMapRegionDto(it.toLong(), "F$it-201", "floor-$it-room") }
    private val wifi = listOf(
        WifiHeatmapAggregate(1, "201", "Demo", 50.0, null, null, null, 3, 2),
        WifiHeatmapAggregate(3, "201", "Demo", 160.0, null, null, null, 7, 3)
    )
    private val mobile = listOf(
        MobileHeatmapAggregate(1, "201", "Demo", "A", 30.0, null, null, 4, 3),
        MobileHeatmapAggregate(3, "201", "Demo", "B", 80.0, null, null, 8, 4),
        MobileHeatmapAggregate(3, "201", "Demo", "C", 10.0, null, null, 6, 4),
        MobileHeatmapAggregate(3, "201", "Demo", null, 0.0, null, null, 16, 5)
    )

    @Test
    fun projectsOverallMobileRowAndBothLayersThroughActiveBindings() {
        val global = HeatmapUiState(
            wifi = HeatmapLayerState.Loaded(wifi),
            mobile = HeatmapLayerState.Loaded(mobile),
            directory = AuditoriumDirectoryState.Loaded(bindings)
        )
        val floor = global.forPlan(third)
        assertEquals(listOf(3L), floor.wifi.data?.map { it.auditoriumId })
        assertEquals(mobile.last(), floor.mobile.data?.single())
        assertEquals(5L, floor.mobile.data?.single()?.installationCount)
        assertEquals(emptyList<MobileHeatmapAggregate>(), global.forPlan(first).mobile.data)
        val visibleBindings = floor.directory.mappings
        assertEquals(setOf("floor-3-room"), HeatmapColorMapper.forAggregates(floor.wifi.data.orEmpty(), visibleBindings).keys)
        assertEquals(mapOf("floor-3-room" to HeatmapColors.Poor),
            HeatmapColorMapper.forAggregates(floor.mobile.data.orEmpty(), visibleBindings))
        assertEquals(HeatmapLayerState.Loaded(emptyList<WifiHeatmapAggregate>()), global.forPlan(second).wifi)
        assertEquals(HeatmapLayerState.Loaded(emptyList<MobileHeatmapAggregate>()), global.forPlan(second).mobile)
        assertEquals(listOf(bindings[1]), global.forPlan(second).directory.mappings)
        assertEquals(wifi, global.wifi.data)
    }

    @Test
    fun preservesIndependentFailuresAndOnlyKeepsCacheForThisFloor() {
        val global = HeatmapUiState(
            wifi = HeatmapLayerState.Failed(wifi),
            mobile = HeatmapLayerState.Loading(mobile),
            directory = AuditoriumDirectoryState.Failed(bindings.take(1))
        )
        assertEquals(HeatmapLayerState.Failed(wifi.take(1)), global.forPlan(first).wifi)
        assertEquals(HeatmapLayerState.Loading(emptyList<MobileHeatmapAggregate>()), global.forPlan(first).mobile)
        assertEquals(HeatmapLayerState.Failed<WifiHeatmapAggregate>(), global.forPlan(second).wifi)
        assertEquals(HeatmapLayerState.Loading<MobileHeatmapAggregate>(), global.forPlan(second).mobile)
        assertEquals(AuditoriumDirectoryState.Failed(emptyList()), global.forPlan(second).directory)
    }

    @Test
    fun appliesTheSameOperatorAcrossFloorsAndKeepsWifiIndependent() {
        val global = HeatmapUiState(
            wifi = HeatmapLayerState.Loaded(wifi),
            mobile = HeatmapLayerState.Loaded(mobile),
            directory = AuditoriumDirectoryState.Loaded(bindings),
            selectedOperator = "B"
        )
        val onThird = global.forPlan(third)
        assertEquals(mobile[1], onThird.mobile.data?.single())
        assertEquals(mapOf("floor-3-room" to HeatmapColors.Good),
            HeatmapColorMapper.forAggregates(onThird.mobile.data.orEmpty(), onThird.directory.mappings))
        val onFirst = global.forPlan(first)
        assertEquals("B", onFirst.selectedOperator)
        assertEquals(emptyList<MobileHeatmapAggregate>(), onFirst.mobile.data)
        assertEquals(global.copy(selectedOperator = null).forPlan(first).wifi, onFirst.wifi)
    }

    @Test
    fun colorsMedianSpeedAtBothThresholdsAndLeavesMissingSpeedUncolored() {
        val expected = listOf(
            null to null, 0.0 to HeatmapColors.Poor, 19.99 to HeatmapColors.Poor,
            20.0 to HeatmapColors.Medium, 49.99 to HeatmapColors.Medium, 50.0 to HeatmapColors.Good
        )
        for ((speed, color) in expected) {
            val row = wifi.first().copy(medianDownloadSpeed = speed)
            val colors = HeatmapColorMapper.forAggregates(listOf(row), bindings)
            assertEquals(color, colors["floor-1-room"])
        }
    }

    @Test
    fun restoresRequestedFloorOrUsesAnAvailableDefault() {
        val saved = third.key.navigationKey
        assertEquals(third, activeFloorPlan(plans, saved, first.key))
        assertEquals(first, activeFloorPlan(plans.take(2), saved, first.key))
        assertEquals(third, activeFloorPlan(listOf(second, third), "missing", first.key))
        assertNull(activeFloorPlan(emptyList(), saved, first.key))
    }

    @Test
    fun historyLabelsResolveAllFloorsAndLeaveUnmappedIdsForExistingFallback() {
        val labels = auditoriumLabels(plans, bindings.associateBy { it.regionId }) { label, key ->
            "$label (floor ${key.floor})"
        }
        assertEquals(mapOf(1L to "201 (floor 1)", 2L to "201 (floor 2)", 3L to "201 (floor 3)"), labels)
        assertNull(labels[99L])
    }

    private fun plan(floor: Int, width: Float, height: Float): FloorPlan {
        val bounds = Rect(0f, 0f, width, height)
        return FloorPlan(FloorPlanKey("demo", floor), FloorCoordinates(width, height, "px", "top-left"), bounds,
            listOf(FloorRegion("floor-$floor-room", "201", listOf(
                bounds.topLeft, Offset(width, 0f), bounds.bottomRight, Offset(0f, height)
            ), bounds.center, "room", true)))
    }
}
