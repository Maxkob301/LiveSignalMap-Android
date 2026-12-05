package com.livesignalmap.mobile.data

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import com.livesignalmap.mobile.data.model.FloorRegion

internal object FloorGeometry {
    fun bounds(regions: List<FloorRegion>): Rect {
        val points = regions.flatMap { it.polygon }
        return Rect(points.minOf { it.x }, points.minOf { it.y }, points.maxOf { it.x }, points.maxOf { it.y })
    }

    fun contains(point: Offset, polygon: List<Offset>): Boolean {
        if (polygon.size < 3) return false
        var inside = false
        var previous = polygon.last()
        for (current in polygon) {
            if ((current.y > point.y) != (previous.y > point.y) &&
                point.x < (previous.x - current.x) * (point.y - current.y) /
                (previous.y - current.y) + current.x
            ) {
                inside = !inside
            }
            previous = current
        }
        return inside
    }
}
