package com.livesignalmap.mobile.data

import com.livesignalmap.mobile.data.model.FloorPlanKey

data class FloorPlanEntry(val key: FloorPlanKey, val assetName: String)

object FloorPlanCatalog {
    val defaultPlan = FloorPlanEntry(FloorPlanKey("str20", 1), "floor_1_android_ready.json")
    val entries = listOf(
        defaultPlan,
        FloorPlanEntry(FloorPlanKey("str20", 2), "floor_str20_2.json"),
        FloorPlanEntry(FloorPlanKey("str20", 3), "floor_str20_3.json"),
        FloorPlanEntry(FloorPlanKey("str20", 4), "floor_str20_4.json")
    )
}
