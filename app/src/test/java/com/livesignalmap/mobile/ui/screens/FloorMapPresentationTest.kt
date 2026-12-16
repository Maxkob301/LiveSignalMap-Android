package com.livesignalmap.mobile.ui.screens

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.Density
import com.livesignalmap.mobile.data.AppMode
import com.livesignalmap.mobile.data.model.AuditoriumMapRegionDto
import com.livesignalmap.mobile.data.model.FloorCoordinates
import com.livesignalmap.mobile.data.model.FloorPlan
import com.livesignalmap.mobile.data.model.FloorPlanKey
import com.livesignalmap.mobile.data.model.FloorRegion
import com.livesignalmap.mobile.domain.model.MobileHeatmapAggregate
import com.livesignalmap.mobile.domain.model.WifiHeatmapAggregate
import com.livesignalmap.mobile.ui.mapper.HeatmapColorMapper
import com.livesignalmap.mobile.ui.mapper.NetworkQuality
import com.livesignalmap.mobile.ui.components.DrawingBounds
import com.livesignalmap.mobile.ui.components.INDICATOR_NO_SPACE
import com.livesignalmap.mobile.ui.components.INDICATOR_OUTSIDE_VIEWPORT
import com.livesignalmap.mobile.ui.components.QualityIndicatorStyle
import com.livesignalmap.mobile.ui.components.firstQualityIndicatorStyle
import com.livesignalmap.mobile.ui.components.qualityIndicatorPixelSize
import com.livesignalmap.mobile.ui.components.selectQualityIndicatorSize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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
        val anchors = floorQualityAnchors(third, floor.directory.mappings)
        assertEquals("floor-3-room", anchors.withQuality(floor.wifi.data.orEmpty()).single().anchor.region.id)
        assertEquals(NetworkQuality.LOW, anchors.withQuality(floor.mobile.data.orEmpty()).single().quality)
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
    fun onlyACompleteDirectoryCanMarkRoomsOutsideMonitoringInEitherMode() {
        val bound = first.regions.single()
        val unbound = bound.copy(id = "floor-1-unbound")
        val plan = first.copy(regions = listOf(bound, unbound))
        val loadingAndFailure = listOf(
            AuditoriumDirectoryState.Loading(),
            AuditoriumDirectoryState.Failed(emptyList()),
            AuditoriumDirectoryState.Loading(bindings),
            AuditoriumDirectoryState.Failed(bindings)
        )
        for (mode in AppMode.entries) {
            for (directory in loadingAndFailure) {
                val state = HeatmapUiState(appMode = mode, directory = directory).forPlan(plan)
                assertTrue(state.directory.unmonitoredRegionIds(plan).isEmpty())
                if (directory.mappings.isNotEmpty()) {
                    assertNull(state.directory.noticeFor(bound.id))
                    val anchors = floorQualityAnchors(plan, state.directory.mappings)
                    assertEquals(bound.id, anchors.single().region.id)
                }
            }
            val loaded = HeatmapUiState(
                appMode = mode,
                directory = AuditoriumDirectoryState.Loaded(bindings),
                wifi = HeatmapLayerState.Loaded(emptyList())
            ).forPlan(plan)
            assertEquals(setOf(unbound.id), loaded.directory.unmonitoredRegionIds(plan))
            val markers = floorQualityAnchors(plan, loaded.directory.mappings).withQuality(loaded.wifi.data.orEmpty())
            assertEquals(bound.id, markers.single().anchor.region.id)
            assertEquals(NetworkQuality.NO_DATA, markers.single().quality)
        }
        val emptyDirectory = AuditoriumDirectoryState.Loaded(emptyList())
        assertEquals(setOf(bound.id, unbound.id), emptyDirectory.unmonitoredRegionIds(plan))
        assertTrue(emptyDirectory.unmonitoredRegionIds(null).isEmpty())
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
        val marker = floorQualityAnchors(third, onThird.directory.mappings).withQuality(onThird.mobile.data.orEmpty()).single()
        assertEquals("floor-3-room", marker.anchor.region.id)
        assertEquals(NetworkQuality.HIGH, marker.quality)
        assertEquals(HeatmapColorMapper.classify(onThird.mobile.data?.single()), marker.quality)
        val onFirst = global.forPlan(first)
        assertEquals("B", onFirst.selectedOperator)
        assertEquals(emptyList<MobileHeatmapAggregate>(), onFirst.mobile.data)
        assertEquals(NetworkQuality.NO_DATA,
            floorQualityAnchors(first, onFirst.directory.mappings).withQuality(onFirst.mobile.data.orEmpty()).single().quality)
        assertEquals(global.copy(selectedOperator = null).forPlan(first).wifi, onFirst.wifi)
    }

    @Test
    fun classifiesMedianSpeedAtBothThresholdsAndKeepsZeroDistinctFromMissing() {
        val expected = listOf(
            null to NetworkQuality.NO_DATA, 0.0 to NetworkQuality.LOW, Math.nextDown(20.0) to NetworkQuality.LOW,
            20.0 to NetworkQuality.MEDIUM, Math.nextDown(50.0) to NetworkQuality.MEDIUM,
            50.0 to NetworkQuality.HIGH, 250.0 to NetworkQuality.HIGH
        )
        for ((speed, quality) in expected) {
            val row = wifi.first().copy(medianDownloadSpeed = speed)
            assertEquals(quality, HeatmapColorMapper.classify(row))
        }
    }

    @Test
    fun rejectsInvalidMedianOrNonpositiveCount() {
        assertEquals(NetworkQuality.NO_DATA, HeatmapColorMapper.classify(null))
        for (invalid in listOf(-1.0, Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY)) {
            assertEquals(NetworkQuality.NO_DATA, HeatmapColorMapper.classify(wifi.first().copy(medianDownloadSpeed = invalid)))
        }
        for (count in listOf(0L, -1L)) {
            assertEquals(NetworkQuality.NO_DATA, HeatmapColorMapper.classify(wifi.first().copy(measurementCount = count)))
        }
    }

    @Test
    fun choosesOneAnchorPerConfirmedAuditoriumWithStableTiesAndDoesNotGroupByNumber() {
        val large = first.regions.single().copy(id = "a")
        val tied = large.copy(id = "b")
        val small = large.copy(id = "0", labelPosition = Offset(5f, 5f))
        val sameNumber = large.copy(id = "different")
        val unbound = large.copy(id = "unbound")
        val corridor = large.copy(id = "hall", type = "corridor")
        val unverified = large.copy(id = "unverified", verified = false)
        val outside = large.copy(id = "outside", labelPosition = Offset(-1f, 4f))
        val plan = first.copy(regions = listOf(tied, small, sameNumber, unbound, corridor, unverified, outside, large))
        val mappings = listOf("0", "b", "a", "different", "hall", "unverified", "outside", "missing").map {
            val id = when (it) {
                "different" -> 2L
                "a", "b", "0" -> 1L
                else -> 3L
            }
            AuditoriumMapRegionDto(id, "Room $id", it)
        }
        val expected = listOf(1L to "a", 2L to "different")
        val anchors = floorQualityAnchors(plan, mappings)
        assertEquals(expected, anchors.map { it.auditoriumId to it.region.id })
        assertEquals(expected, floorQualityAnchors(plan.copy(regions = plan.regions.reversed()), mappings.reversed())
            .map { it.auditoriumId to it.region.id })
    }

    @Test
    fun fixedSizeIndicatorFitsOnlyAfterEnoughZoomAndAvoidsConcaveWalls() {
        val points = listOf(Offset(0f, 0f), Offset(40f, 0f), Offset(40f, 40f), Offset(24f, 40f),
            Offset(24f, 18f), Offset(16f, 18f), Offset(16f, 40f), Offset(0f, 40f))
        val region = first.regions.single().copy(polygon = points, labelPosition = Offset(20f, 12f))
        val anchor = floorQualityAnchors(first.copy(regions = listOf(region)), bindings).single()
        assertFalse(anchor.fits(0.25f, 14f, 12f, -6f, 1.5f))
        assertFalse(anchor.fits(1f, 14f, 12f, 4f, 1.5f))
        assertTrue(anchor.fits(4f, 14f, 12f, 4f, 1.5f))
    }

    @Test
    fun choosesLargestSizeThatFitsInsideRoomAndHidesWhenEverySizeIsTooLarge() {
        val sizes = QualityIndicatorStyle.entries.map { qualityIndicatorPixelSize(Density(1f), it, NetworkQuality.HIGH) }
        val viewport = Size(80f, 80f)
        val occupied = DrawingBounds(0)
        for ((roomSize, expected) in listOf(
            20f to QualityIndicatorStyle.DETAIL.ordinal, 14f to QualityIndicatorStyle.OVERVIEW.ordinal,
            12f to INDICATOR_NO_SPACE, 10f to INDICATOR_NO_SPACE
        )) {
            val anchor = floorQualityAnchors(plan(1, roomSize, roomSize), bindings).single()
            assertEquals(expected, selectQualityIndicatorSize(
                anchor, Offset(40f, 40f), 1f, null, viewport, 1.5f, sizes, occupied
            ))
        }
    }

    @Test
    fun smallerSizeCanAvoidANeighborALabelOrTheViewportEdge() {
        val sizes = QualityIndicatorStyle.entries.map { qualityIndicatorPixelSize(Density(1f), it, NetworkQuality.HIGH) }
        val anchor = floorQualityAnchors(first, bindings).single()
        val viewport = Size(80f, 80f)
        val occupied = DrawingBounds(1)
        occupied.add(46.75f, 28f, 65f, 48f)
        assertEquals(QualityIndicatorStyle.OVERVIEW.ordinal, selectQualityIndicatorSize(
            anchor, Offset(40f, 40f), 1f, null, viewport, 1.5f, sizes, occupied
        ))
        occupied.clear()
        occupied.add(32f, 55f, 49f, 65f)
        assertEquals(QualityIndicatorStyle.OVERVIEW.ordinal, selectQualityIndicatorSize(
            anchor, Offset(40f, 40f), 1f, 5f, viewport, 1.5f, sizes, occupied
        ))
        assertEquals(QualityIndicatorStyle.OVERVIEW.ordinal, selectQualityIndicatorSize(
            anchor, Offset(5f, 40f), 1f, null, viewport, 1.5f, sizes, occupied
        ))
        assertEquals(INDICATOR_OUTSIDE_VIEWPORT, selectQualityIndicatorSize(
            anchor, Offset(3f, 40f), 1f, null, viewport, 1.5f, sizes, occupied
        ))
    }

    @Test
    fun mapUsesOverviewBelowNumberThresholdAndPrefersDetailWhenNumbersAppear() {
        val sizes = QualityIndicatorStyle.entries.map { qualityIndicatorPixelSize(Density(2f), it, NetworkQuality.HIGH) }
        val anchor = floorQualityAnchors(first, bindings).single()
        val viewport = Size(160f, 160f)
        val occupied = DrawingBounds(0)
        assertEquals(QualityIndicatorStyle.OVERVIEW, firstQualityIndicatorStyle(1f))
        assertEquals(QualityIndicatorStyle.OVERVIEW, firstQualityIndicatorStyle(Math.nextDown(1.5f)))
        assertEquals(QualityIndicatorStyle.DETAIL, firstQualityIndicatorStyle(1.5f))
        assertEquals(QualityIndicatorStyle.DETAIL, firstQualityIndicatorStyle(8f))
        for (zoom in listOf(1f, 1.5f)) {
            val preferred = firstQualityIndicatorStyle(zoom)
            assertEquals(preferred.ordinal, selectQualityIndicatorSize(
                anchor, Offset(80f, 80f), zoom, null, viewport, 3f, sizes, occupied, preferred.ordinal
            ))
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
