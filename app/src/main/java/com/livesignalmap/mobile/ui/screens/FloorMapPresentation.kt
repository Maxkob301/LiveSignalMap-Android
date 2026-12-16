package com.livesignalmap.mobile.ui.screens

import com.livesignalmap.mobile.data.model.AuditoriumMapRegionDto
import com.livesignalmap.mobile.data.model.FloorPlan
import com.livesignalmap.mobile.data.model.FloorPlanKey
import com.livesignalmap.mobile.domain.model.MobileHeatmapAggregate
import com.livesignalmap.mobile.domain.model.HeatmapAggregate
import com.livesignalmap.mobile.ui.components.FloorQualityAnchor
import com.livesignalmap.mobile.ui.components.FloorQualityMarker
import com.livesignalmap.mobile.ui.mapper.HeatmapColorMapper

internal val FloorPlanKey.navigationKey: String
    get() = "$buildingKey:$floor"

internal fun activeFloorPlan(
    plans: List<FloorPlan>,
    requestedKey: String,
    defaultKey: FloorPlanKey
): FloorPlan? = plans.firstOrNull { it.key.navigationKey == requestedKey }
    ?: plans.firstOrNull { it.key == defaultKey }
    ?: plans.minWithOrNull(compareBy<FloorPlan> { it.key.buildingKey }.thenByDescending { it.key.floor })

internal fun HeatmapUiState.forPlan(plan: FloorPlan?): HeatmapUiState {
    val regionIds = plan?.regions.orEmpty().mapTo(hashSetOf()) { it.id }
    val bindings = directory.mappings.filter { it.regionId in regionIds }
    val auditoriumIds = bindings.mapTo(hashSetOf()) { it.auditoriumId }
    val floorDirectory = when (directory) {
        is AuditoriumDirectoryState.Loading -> AuditoriumDirectoryState.Loading(bindings)
        is AuditoriumDirectoryState.Loaded -> AuditoriumDirectoryState.Loaded(bindings)
        is AuditoriumDirectoryState.Failed -> AuditoriumDirectoryState.Failed(bindings)
    }
    return copy(
        directory = floorDirectory,
        wifi = wifi.withFloorData { it.auditoriumId in auditoriumIds },
        mobile = mobile.withFloorData { it.auditoriumId in auditoriumIds }
            .filterByOperator(selectedOperator)
    )
}

private fun <T> HeatmapLayerState<T>.withFloorData(matches: (T) -> Boolean): HeatmapLayerState<T> =
    when (this) {
        is HeatmapLayerState.Loaded -> HeatmapLayerState.Loaded(data.filter(matches))
        is HeatmapLayerState.Loading -> HeatmapLayerState.Loading(data?.filter(matches)?.takeIf { it.isNotEmpty() })
        is HeatmapLayerState.Failed -> HeatmapLayerState.Failed(data?.filter(matches)?.takeIf { it.isNotEmpty() })
    }

private fun HeatmapLayerState<MobileHeatmapAggregate>.filterByOperator(
    operator: String?
): HeatmapLayerState<MobileHeatmapAggregate> = when (this) {
    is HeatmapLayerState.Loaded -> copy(data = data.filter { it.operator == operator })
    is HeatmapLayerState.Loading -> copy(data = data?.filter { it.operator == operator })
    is HeatmapLayerState.Failed -> copy(data = data?.filter { it.operator == operator })
}

internal fun AuditoriumDirectoryState.unmonitoredRegionIds(plan: FloorPlan?): Set<String> {
    if (this !is AuditoriumDirectoryState.Loaded || plan == null) return emptySet()
    val boundIds = mappings.mapTo(hashSetOf()) { it.regionId }
    return plan.regions.mapNotNullTo(hashSetOf()) { region -> region.id.takeUnless(boundIds::contains) }
}

internal fun floorQualityAnchors(
    plan: FloorPlan,
    bindings: List<AuditoriumMapRegionDto>
): List<FloorQualityAnchor> {
    val rooms = plan.regions.associateBy { it.id }
    val preferred = compareByDescending<FloorQualityAnchor> { it.clearanceSquared }.thenBy { it.region.id }
    return bindings.distinctBy { it.regionId }.mapNotNull { binding ->
        val room = rooms[binding.regionId] ?: return@mapNotNull null
        if (!room.verified || (room.type != "room" && room.type != "service")) return@mapNotNull null
        FloorQualityAnchor.create(binding.auditoriumId, room)
    }.groupBy { it.auditoriumId }.entries.sortedBy { it.key }.map { (_, anchors) ->
        anchors.minWith(preferred)
    }
}

internal fun List<FloorQualityAnchor>.withQuality(aggregates: List<HeatmapAggregate>): List<FloorQualityMarker> {
    val byAuditorium = aggregates.distinctBy { it.auditoriumId }.associateBy { it.auditoriumId }
    return map { anchor -> FloorQualityMarker(anchor, HeatmapColorMapper.classify(byAuditorium[anchor.auditoriumId])) }
}

internal fun auditoriumLabels(
    plans: List<FloorPlan>,
    bindings: Map<String, AuditoriumMapRegionDto>,
    withLocation: (String, FloorPlanKey) -> String
): Map<Long, String> = buildMap {
    for (plan in plans) {
        for (region in plan.regions) {
            val binding = bindings[region.id] ?: continue
            val label = region.number?.takeIf { it.isNotBlank() } ?: binding.roomCode?.takeIf { it.isNotBlank() }
                ?: continue
            if (binding.auditoriumId !in this) {
                put(binding.auditoriumId, if (plans.size > 1) withLocation(label, plan.key) else label)
            }
        }
    }
}
