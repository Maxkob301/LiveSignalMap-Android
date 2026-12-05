package com.livesignalmap.mobile.ui.components

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import com.livesignalmap.mobile.data.FloorGeometry
import com.livesignalmap.mobile.data.model.FloorPlan
import com.livesignalmap.mobile.data.model.FloorRegion
import kotlin.math.min

internal class FloorPlanTransform private constructor(
    private val bounds: Rect,
    private val viewport: Size,
    private val baseScale: Float
) {
    private val mapSize = Size(bounds.width * baseScale, bounds.height * baseScale)
    private val center = Offset(viewport.width / 2f, viewport.height / 2f)
    private val start = Offset((viewport.width - mapSize.width) / 2f, (viewport.height - mapSize.height) / 2f)

    fun toScreen(point: Offset, zoom: Float, pan: Offset): Offset =
        ((point - bounds.topLeft) * baseScale + start - center) * zoom + center + pan

    fun toPlan(point: Offset, zoom: Float, pan: Offset): Offset =
        ((point - center - pan) / zoom + center - start) / baseScale + bounds.topLeft

    fun horizontalLength(length: Float, zoom: Float): Float = length * baseScale * zoom

    fun hitTest(plan: FloorPlan, point: Offset, zoom: Float, pan: Offset): FloorRegion? {
        val planPoint = toPlan(point, zoom, pan)
        return plan.regions.lastOrNull { FloorGeometry.contains(planPoint, it.polygon) }
    }

    fun panAfterGesture(
        centroid: Offset,
        panChange: Offset,
        pan: Offset,
        oldZoom: Float,
        newZoom: Float,
        bottomOcclusion: Float = 0f
    ): Offset {
        val fromCenter = centroid - center
        val proposed = fromCenter - (fromCenter - pan) * (newZoom / oldZoom) + panChange
        val maxX = ((mapSize.width * newZoom - viewport.width) / 2f).coerceAtLeast(0f)
        val maxY = ((mapSize.height * newZoom - viewport.height) / 2f).coerceAtLeast(0f)
        return Offset(proposed.x.coerceIn(-maxX, maxX), proposed.y.coerceIn(-maxY - bottomOcclusion, maxY))
    }

    fun revealAboveCard(point: Offset, zoom: Float, pan: Offset, bottomOcclusion: Float, margin: Float): Offset {
        val visibleBottom = (viewport.height - bottomOcclusion - margin).coerceAtLeast(margin)
        val hiddenDistance = (toScreen(point, zoom, pan).y - visibleBottom).coerceAtLeast(0f)
        return pan.copy(y = pan.y - hiddenDistance)
    }

    companion object {
        fun fit(bounds: Rect, viewport: Size, padding: Float): FloorPlanTransform? {
            val width = viewport.width - 2f * padding
            val height = viewport.height - 2f * padding
            if (bounds.width <= 0f || bounds.height <= 0f || width <= 0f || height <= 0f) return null
            val scale = min(width / bounds.width, height / bounds.height)
            if (!scale.isFinite() || scale <= 0f) return null
            return FloorPlanTransform(bounds, viewport, scale)
        }
    }
}
