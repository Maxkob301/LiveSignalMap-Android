package com.livesignalmap.mobile.ui.components

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import com.livesignalmap.mobile.data.FloorGeometry
import com.livesignalmap.mobile.data.model.FloorRegion
import com.livesignalmap.mobile.ui.mapper.NetworkQuality
import kotlin.math.max
import kotlin.math.min

internal class FloorQualityAnchor private constructor(
    val auditoriumId: Long,
    val region: FloorRegion,
    val clearanceSquared: Float
) {
    val position: Offset get() = region.labelPosition

    fun fits(scale: Float, width: Float, height: Float, topFromAnchor: Float, margin: Float): Boolean {
        val halfWidth = (width / 2 + margin) / scale
        // The envelope includes the interior anchor even when the indicator sits below its label.
        val top = min(0f, topFromAnchor - margin) / scale
        val bottom = max(0f, topFromAnchor + height + margin) / scale
        val reach = max(-top, bottom)
        if (halfWidth * halfWidth + reach * reach < clearanceSquared) return true

        val leftEdge = position.x - halfWidth
        val rightEdge = position.x + halfWidth
        val topEdge = position.y + top
        val bottomEdge = position.y + bottom
        var previous = region.polygon.last()
        for (point in region.polygon) {
            if (edgeIntersectsBox(previous, point, leftEdge, topEdge, rightEdge, bottomEdge)) return false
            previous = point
        }
        return true
    }

    companion object {
        fun create(auditoriumId: Long, region: FloorRegion): FloorQualityAnchor? {
            val anchor = region.labelPosition
            if (!FloorGeometry.contains(anchor, region.polygon)) return null
            var nearest = Float.POSITIVE_INFINITY
            var previous = region.polygon.last()
            for (point in region.polygon) {
                val edge = point - previous
                val offset = anchor - previous
                val lengthSquared = edge.getDistanceSquared()
                val fraction = if (lengthSquared > 0) {
                    ((offset.x * edge.x + offset.y * edge.y) / lengthSquared).coerceIn(0f, 1f)
                } else 0f
                nearest = min(nearest, (offset - edge * fraction).getDistanceSquared())
                previous = point
            }
            return if (nearest > 0f) FloorQualityAnchor(auditoriumId, region, nearest) else null
        }
    }
}

internal data class FloorQualityMarker(val anchor: FloorQualityAnchor, val quality: NetworkQuality)

internal const val INDICATOR_OUTSIDE_VIEWPORT = -1
internal const val INDICATOR_NO_SPACE = -2

internal fun qualityIndicatorTopLeft(center: Offset, size: Size, labelOffset: Float?): Offset =
    center + Offset(-size.width / 2f, labelOffset ?: -size.height / 2f)

/** Returns the index of the largest fitting size. Sizes must be ordered largest first. */
internal fun selectQualityIndicatorSize(
    anchor: FloorQualityAnchor,
    screen: Offset,
    scale: Float,
    labelOffset: Float?,
    viewport: Size,
    margin: Float,
    sizes: List<Size>,
    occupied: DrawingBounds,
    startIndex: Int = 0
): Int {
    var reason = INDICATOR_OUTSIDE_VIEWPORT
    for (index in startIndex until sizes.size) {
        val size = sizes[index]
        val position = qualityIndicatorTopLeft(screen, size, labelOffset)
        val right = position.x + size.width
        val bottom = position.y + size.height
        if (position.x < 0f || position.y < 0f || right > viewport.width || bottom > viewport.height) continue
        reason = INDICATOR_NO_SPACE
        val topFromAnchor = labelOffset ?: -size.height / 2f
        if (anchor.fits(scale, size.width, size.height, topFromAnchor, margin) &&
            !occupied.overlaps(position.x - margin, position.y - margin, right + margin, bottom + margin)
        ) return index
    }
    return reason
}

/** Reused screen-space label and marker bounds. */
internal class DrawingBounds(capacity: Int) {
    private val coordinates = FloatArray(capacity * 4)
    private var size = 0

    fun clear() { size = 0 }

    fun add(left: Float, top: Float, right: Float, bottom: Float) {
        coordinates[size++] = left
        coordinates[size++] = top
        coordinates[size++] = right
        coordinates[size++] = bottom
    }

    fun overlaps(left: Float, top: Float, right: Float, bottom: Float): Boolean {
        for (index in 0 until size step 4) {
            if (left < coordinates[index + 2] && right > coordinates[index] &&
                top < coordinates[index + 3] && bottom > coordinates[index + 1]
            ) return true
        }
        return false
    }
}

private fun edgeIntersectsBox(a: Offset, b: Offset, left: Float, top: Float, right: Float, bottom: Float): Boolean {
    if (max(a.x, b.x) < left || min(a.x, b.x) > right || max(a.y, b.y) < top || min(a.y, b.y) > bottom) {
        return false
    }
    val dx = b.x - a.x
    val dy = b.y - a.y
    if (dx == 0f || dy == 0f) return true
    val x1 = (left - a.x) / dx
    val x2 = (right - a.x) / dx
    val y1 = (top - a.y) / dy
    val y2 = (bottom - a.y) / dy
    return maxOf(0f, min(x1, x2), min(y1, y2)) <= minOf(1f, max(x1, x2), max(y1, y2))
}
