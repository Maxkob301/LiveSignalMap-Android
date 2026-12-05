package com.livesignalmap.mobile.ui.screens

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import com.livesignalmap.mobile.data.model.AuditoriumMapRegionDto
import com.livesignalmap.mobile.data.model.FloorCoordinates
import com.livesignalmap.mobile.data.model.FloorPlan
import com.livesignalmap.mobile.data.model.FloorPlanKey
import com.livesignalmap.mobile.data.model.FloorRegion
import com.livesignalmap.mobile.data.model.MobileHeatmapDto
import com.livesignalmap.mobile.data.model.WifiHeatmapDto
import com.livesignalmap.mobile.ui.mapper.HeatmapColorMapper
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
        WifiHeatmapDto(1, "201", "Demo", 50.0, null, null, 3),
        WifiHeatmapDto(3, "201", "Demo", 160.0, null, null, 7)
    )
    private val mobile = listOf(
        MobileHeatmapDto(1, "201", "Demo", "A", 30.0, null, null, 4),
        MobileHeatmapDto(3, "201", "Demo", "B", 80.0, null, null, 8),
        MobileHeatmapDto(3, "201", "Demo", "C", 10.0, null, null, 6)
    )

    @Test
    fun projectsBothLayersThroughActiveBindingsAndKeepsOperators() {
        val global = HeatmapUiState(
            wifi = HeatmapLayerState.Loaded(wifi),
            mobile = HeatmapLayerState.Loaded(mobile),
            directory = AuditoriumDirectoryState.Loaded(bindings)
        )
        val floor = global.forPlan(third)
        assertEquals(listOf(3L), floor.wifi.data?.map { it.auditoriumId })
        assertEquals(listOf("B", "C"), floor.mobile.data?.map { it.operator })
        val visibleBindings = floor.directory.mappings
        assertEquals(setOf("floor-3-room"), HeatmapColorMapper.forWifi(floor.wifi.data.orEmpty(), visibleBindings).keys)
        assertEquals(setOf("floor-3-room"), HeatmapColorMapper.forMobile(floor.mobile.data.orEmpty(), visibleBindings).keys)
        assertEquals(HeatmapLayerState.Loaded(emptyList<WifiHeatmapDto>()), global.forPlan(second).wifi)
        assertEquals(HeatmapLayerState.Loaded(emptyList<MobileHeatmapDto>()), global.forPlan(second).mobile)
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
        assertEquals(HeatmapLayerState.Loading(mobile.take(1)), global.forPlan(first).mobile)
        assertEquals(HeatmapLayerState.Failed<WifiHeatmapDto>(), global.forPlan(second).wifi)
        assertEquals(HeatmapLayerState.Loading<MobileHeatmapDto>(), global.forPlan(second).mobile)
        assertEquals(AuditoriumDirectoryState.Failed(emptyList()), global.forPlan(second).directory)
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
