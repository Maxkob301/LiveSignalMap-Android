package com.livesignalmap.mobile.data

import java.math.BigDecimal

/** Source or rendered coordinates expressed as exact decimals for topology checks. */
internal data class ExactFloorPoint(val x: BigDecimal, val y: BigDecimal)

internal class ExactFloorPolygon(private val vertices: List<ExactFloorPoint>) {
    private val edges = vertices.indices.map { Edge(vertices[it], vertices[(it + 1) % vertices.size]) }
    private val bounds = Bounds(
        vertices.minOf { it.x }, vertices.minOf { it.y },
        vertices.maxOf { it.x }, vertices.maxOf { it.y }
    )

    fun hasArea(): Boolean {
        val origin = vertices.first()
        return edges.fold(BigDecimal.ZERO) { area, edge -> area + cross(origin, edge.a, edge.b) }.signum() != 0
    }

    fun selfIntersects(): Boolean {
        for ((i, edge) in edges.withIndex()) {
            val next = edges[(i + 1) % edges.size]
            // Adjacency permits a shared endpoint but not backtracking along the previous edge.
            if (edge.contains(next.b) || next.contains(edge.a)) return true
            for (j in i + 2 until edges.size) {
                if (i == 0 && j == edges.lastIndex) continue
                val other = edges[j]
                if (edge.bounds.touches(other.bounds) && (
                        edge.crosses(other) || edge.contains(other.a) || edge.contains(other.b) ||
                            other.contains(edge.a) || other.contains(edge.b)
                    )
                ) return true
            }
        }
        return false
    }

    fun strictlyContains(point: ExactFloorPoint): Boolean {
        var inside = false
        for (edge in edges) {
            if (edge.contains(point)) return false
            if (edge.spans(point.y) &&
                cross(edge.a, edge.b, point).signum() == edge.b.y.compareTo(edge.a.y)
            ) inside = !inside
        }
        return inside
    }

    fun interiorsOverlap(other: ExactFloorPolygon): Boolean {
        if (!bounds.overlaps(other.bounds)) return false
        if (edges.any { edge -> other.edges.any(edge::crosses) }) return true

        // Without proper edge crossings, horizontal interval endpoints cannot change
        // order between vertex heights. One exact sample per open band is sufficient.
        val low = bounds.top.max(other.bounds.top)
        val high = bounds.bottom.min(other.bounds.bottom)
        val heights = (vertices.asSequence() + other.vertices.asSequence())
            .map { it.y }.filter { it > low && it < high }.toMutableSet()
            .apply { add(low); add(high) }.sorted()
        return heights.zipWithNext().any { (a, b) ->
            val y = (a + b) * HALF
            val first = intervalsAt(y)
            val second = other.intervalsAt(y)
            first.any { (left, right) ->
                second.any { (otherLeft, otherRight) -> left < otherRight && otherLeft < right }
            }
        }
    }

    private fun intervalsAt(y: BigDecimal): List<Pair<Ratio, Ratio>> =
        edges.filter { it.spans(y) }.map { it.xAt(y) }.sorted()
            .chunked(2) { (left, right) -> left to right }

    private data class Bounds(
        val left: BigDecimal,
        val top: BigDecimal,
        val right: BigDecimal,
        val bottom: BigDecimal
    ) {
        fun touches(other: Bounds): Boolean =
            left <= other.right && other.left <= right && top <= other.bottom && other.top <= bottom

        fun overlaps(other: Bounds): Boolean =
            left < other.right && other.left < right && top < other.bottom && other.top < bottom
    }

    private class Edge(val a: ExactFloorPoint, val b: ExactFloorPoint) {
        val bounds = Bounds(a.x.min(b.x), a.y.min(b.y), a.x.max(b.x), a.y.max(b.y))

        fun spans(y: BigDecimal): Boolean = (a.y > y) != (b.y > y)

        fun contains(point: ExactFloorPoint): Boolean =
            point.x >= bounds.left && point.x <= bounds.right &&
                point.y >= bounds.top && point.y <= bounds.bottom && cross(a, b, point).signum() == 0

        fun crosses(other: Edge): Boolean =
            bounds.touches(other.bounds) &&
                cross(a, b, other.a).signum() * cross(a, b, other.b).signum() < 0 &&
                cross(other.a, other.b, a).signum() * cross(other.a, other.b, b).signum() < 0

        fun xAt(y: BigDecimal): Ratio {
            val (low, high) = if (a.y < b.y) a to b else b to a
            val height = high.y - low.y
            return Ratio(low.x * height + (y - low.y) * (high.x - low.x), height)
        }
    }

    // Intersections with a scanline need not be terminating decimals. Cross multiplication
    // orders these fractions without division or rounding. The denominator is positive.
    private data class Ratio(val numerator: BigDecimal, val denominator: BigDecimal) : Comparable<Ratio> {
        override fun compareTo(other: Ratio): Int =
            (numerator * other.denominator).compareTo(other.numerator * denominator)
    }

    private companion object {
        val HALF = BigDecimal("0.5")

        fun cross(a: ExactFloorPoint, b: ExactFloorPoint, p: ExactFloorPoint): BigDecimal =
            (b.x - a.x) * (p.y - a.y) - (b.y - a.y) * (p.x - a.x)
    }
}
