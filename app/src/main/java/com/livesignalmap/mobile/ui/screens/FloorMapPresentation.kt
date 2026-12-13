package com.livesignalmap.mobile.ui.screens

import com.livesignalmap.mobile.data.model.AuditoriumMapRegionDto
import com.livesignalmap.mobile.data.model.FloorPlan
import com.livesignalmap.mobile.data.model.FloorPlanKey
import com.livesignalmap.mobile.domain.model.MobileHeatmapAggregate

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
