package com.livesignalmap.mobile.ui.components

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import com.livesignalmap.mobile.data.model.FloorCoordinates
import com.livesignalmap.mobile.data.model.FloorPlan
import com.livesignalmap.mobile.data.model.FloorPlanKey
import com.livesignalmap.mobile.data.model.FloorRegion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FloorPlanTransformTest {
    @Test
    fun cardRevealsOnlyAnObscuredPointAndAllowsPanningAtFitZoom() {
        val transform = requireNotNull(FloorPlanTransform.fit(
            Rect(0f, 0f, 400f, 200f), Size(400f, 500f), 24f
        ))
        val pan = Offset(0f, 15f)
        val visible = Offset(100f, 40f)
        val occluded = Offset(100f, 175f)
        assertEquals(pan, transform.revealAboveCard(visible, 1f, pan, 160f, 24f))
        val revealed = transform.revealAboveCard(occluded, 1f, pan, 160f, 24f)
        assertEquals(316f, transform.toScreen(occluded, 1f, revealed).y, 0.0001f)
        assertEquals(Offset(0f, -70f), transform.panAfterGesture(
            Offset.Zero, Offset(0f, -70f), Offset.Zero, 1f, 1f, bottomOcclusion = 160f
        ))
    }

    @Test
    fun legacyBoundsHaveTheSameFitAsBefore() {
        val bounds = Rect(756.52f, 459.36f, 1668.82f, 1270.03f)
        val viewport = Size(400f, 600f)
        val transform = requireNotNull(FloorPlanTransform.fit(bounds, viewport, 24f))
        val displayedHeight = bounds.height * (352f / bounds.width)
        assertPoint(Offset(24f, (600 - displayedHeight) / 2), transform.toScreen(bounds.topLeft, 1f, Offset.Zero))
        assertPoint(Offset(376f, (600 + displayedHeight) / 2), transform.toScreen(bounds.bottomRight, 1f, Offset.Zero))
    }

    @Test
    fun forwardAndInverseComposeForDifferentAspectRatios() {
        for (bounds in listOf(Rect(4f, 12f, 104f, 32f), Rect(0f, 0f, 20f, 100f))) {
            val transform = requireNotNull(FloorPlanTransform.fit(bounds, Size(400f, 300f), 24f))
            val pan = Offset(-32f, 17f)
            val point = bounds.center
            assertPoint(point, transform.toPlan(transform.toScreen(point, 3f, pan), 3f, pan))
        }
        assertNull(FloorPlanTransform.fit(Rect(0f, 0f, 100f, 20f), Size(20f, 30f), 24f))
    }

    @Test
    fun hitTestUsesCurrentZoomAndPanAndKeepsTopmostRegion() {
        val bounds = Rect(0f, 0f, 100f, 60f)
        val shape = listOf(Offset(20f, 20f), Offset(40f, 20f), Offset(40f, 40f), Offset(20f, 40f))
        val room = FloorRegion("a", null, shape, Offset(30f, 30f), "room", true)
        val overlay = room.copy(id = "b")
        val plan = FloorPlan(FloorPlanKey("test", 1), FloorCoordinates(100f, 60f, "px", "top-left"), bounds,
            listOf(room, overlay))
        val transform = requireNotNull(FloorPlanTransform.fit(bounds, Size(400f, 300f), 24f))
        val zoom = 2.5f
        val pan = Offset(74f, -44f)
        val tap = transform.toScreen(room.labelPosition, zoom, pan)
        assertEquals(overlay, transform.hitTest(plan, tap, zoom, pan))
        assertNull(transform.hitTest(plan, transform.toScreen(Offset(15f, 15f), zoom, pan), zoom, pan))
    }

    @Test
    fun zoomKeepsGestureAnchorAndPanStaysWithinMap() {
        val viewport = Size(400f, 300f)
        val transform = requireNotNull(FloorPlanTransform.fit(Rect(0f, 0f, 100f, 100f), viewport, 24f))
        val centroid = Offset(240f, 179f)
        val pan = transform.panAfterGesture(centroid, Offset.Zero, Offset.Zero, 1f, 3f)
        val anchored = transform.toPlan(centroid, 1f, Offset.Zero)
        assertPoint(centroid, transform.toScreen(anchored, 3f, pan))
        assertPoint(Offset.Zero, transform.panAfterGesture(centroid, Offset(999f, 999f), pan, 3f, 1f))
    }

    private fun assertPoint(expected: Offset, actual: Offset) {
        assertEquals(expected.x, actual.x, 0.0001f)
        assertEquals(expected.y, actual.y, 0.0001f)
    }
}
