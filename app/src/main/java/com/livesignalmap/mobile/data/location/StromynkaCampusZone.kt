package com.livesignalmap.mobile.data.location

import com.livesignalmap.mobile.domain.model.CampusLocationCheck
import com.livesignalmap.mobile.domain.model.CampusLocationStatus
import com.livesignalmap.mobile.domain.model.LocalOnlyReason
import kotlin.math.cos
import kotlin.math.hypot

internal data class CampusFix(
    val latitude: Double,
    val longitude: Double,
    val accuracyMeters: Double,
    val elapsedMillis: Long
)

internal object StromynkaCampusZone {
    private const val CENTER_LATITUDE = 55.7937676
    private const val CENTER_LONGITUDE = 37.7014017
    private const val MAX_FIX_AGE_MILLIS = 15_000L
    private const val MAX_ACCURACY_METERS = 35.0
    private const val MAP_MARGIN_METERS = 5.0
    private val metersPerLongitudeDegree = 111_320.0 * cos(Math.toRadians(CENTER_LATITUDE))

    // Внешний контур участка на Стромынке из OpenStreetMap relation/2799811.
    // Остальные контуры этого отношения относятся к другим кампусам.
    private val boundary = listOf(
        project(55.7934454, 37.7032932),
        project(55.7935818, 37.7031417),
        project(55.7937690, 37.7029261),
        project(55.7937835, 37.7029091),
        project(55.7937967, 37.7028935),
        project(55.7938227, 37.7028630),
        project(55.7939746, 37.7033424),
        project(55.7944904, 37.7027539),
        project(55.7944707, 37.7025528),
        project(55.7944251, 37.7021868),
        project(55.7943859, 37.7018721),
        project(55.7943701, 37.7017428),
        project(55.7943647, 37.7016887),
        project(55.7943550, 37.7015840),
        project(55.7942767, 37.7013460),
        project(55.7943049, 37.7012978),
        project(55.7943157, 37.7012761),
        project(55.7943199, 37.7011581),
        project(55.7944640, 37.7005395),
        project(55.7944365, 37.7003054),
        project(55.7944077, 37.7000969),
        project(55.7941812, 37.6994082),
        project(55.7940280, 37.6995677),
        project(55.7939945, 37.6996025),
        project(55.7939791, 37.6995541),
        project(55.7937499, 37.6995286),
        project(55.7934838, 37.6992108),
        project(55.7934529, 37.6992296),
        project(55.7931254, 37.7003677),
        project(55.7930837, 37.7005503),
        project(55.7932847, 37.7011613),
        project(55.7935427, 37.7019458),
        project(55.7934308, 37.7020708),
        project(55.7933536, 37.7021558),
        project(55.7931888, 37.7023356),
        project(55.7931230, 37.7021437),
        project(55.7928431, 37.7024318),
        project(55.7930043, 37.7029172),
        project(55.7932076, 37.7035079),
        project(55.7933247, 37.7033856),
        project(55.7934229, 37.7032766),
        project(55.7934334, 37.7033065)
    )
    private val edges = (boundary + boundary.first()).zipWithNext()

    fun evaluate(fix: CampusFix, nowMillis: Long): CampusLocationCheck {
        val age = nowMillis - fix.elapsedMillis
        if (age !in 0..MAX_FIX_AGE_MILLIS) {
            return CampusLocationCheck.unknown(LocalOnlyReason.LOCATION_STALE)
        }
        if (!fix.accuracyMeters.isFinite() || fix.accuracyMeters <= 0 ||
            fix.accuracyMeters > MAX_ACCURACY_METERS ||
            !fix.hasValidCoordinates()
        ) {
            return CampusLocationCheck.unknown(LocalOnlyReason.LOCATION_ACCURACY)
        }

        val point = project(fix.latitude, fix.longitude)
        // Android сообщает радиус точности с вероятностью 68%. Добавляем запас к радиусу и контуру.
        val uncertainty = 2 * fix.accuracyMeters + MAP_MARGIN_METERS
        if (distanceToBoundary(point) <= uncertainty) {
            return CampusLocationCheck.unknown(LocalOnlyReason.LOCATION_NEAR_BOUNDARY)
        }

        val inside = edges.count { (a, b) -> point.crosses(a, b) } % 2 == 1
        return CampusLocationCheck(
            status = if (inside) CampusLocationStatus.INSIDE else CampusLocationStatus.OUTSIDE,
            reason = if (inside) null else LocalOnlyReason.OUTSIDE_CAMPUS,
            validUntilMillis = fix.elapsedMillis + MAX_FIX_AGE_MILLIS
        )
    }

    fun boundaryDistanceMeters(fix: CampusFix): Double? =
        fix.takeIf { it.hasValidCoordinates() }?.let {
            distanceToBoundary(project(it.latitude, it.longitude))
        }

    private fun CampusFix.hasValidCoordinates() =
        latitude in -90.0..90.0 && longitude in -180.0..180.0

    private fun distanceToBoundary(point: Point) =
        edges.minOf { (a, b) -> point.distanceToSegment(a, b) }

    private fun project(latitude: Double, longitude: Double) = Point(
        x = (longitude - CENTER_LONGITUDE) * metersPerLongitudeDegree,
        y = (latitude - CENTER_LATITUDE) * 111_132.0
    )

    private data class Point(val x: Double, val y: Double) {
        fun crosses(a: Point, b: Point): Boolean =
            (a.y > y) != (b.y > y) && x < a.x + (b.x - a.x) * (y - a.y) / (b.y - a.y)

        fun distanceToSegment(a: Point, b: Point): Double {
            val dx = b.x - a.x
            val dy = b.y - a.y
            val t = (((x - a.x) * dx + (y - a.y) * dy) / (dx * dx + dy * dy)).coerceIn(0.0, 1.0)
            return hypot(x - (a.x + t * dx), y - (a.y + t * dy))
        }
    }
}
